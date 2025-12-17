// Copyright 2024 Google Inc. All Rights Reserved.
package com.droidlogic.tvinput.settings;

import android.content.ContentResolver;
import android.content.Context;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import androidx.annotation.NonNull;
import androidx.annotation.StringDef;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.*;

/**
 * Util class to redirect to input settings Slice and access extra input settings.
 */
public class InputSettings {
    private static final String TAG = "InputSettings";
    /**
     * deeplink intent Action to launch parental rating lock settings
     */
    public static final String TV_INPUT_HDMI_EDID_VERSION = "tv_input_hdmi_edid_version";

    public static final String HDMI_EDID_VERSION_UNDEFINED = "edid_undefined";
    public static final String HDMI_EDID_VERSION_AUTO = "edid_auto";
    public static final String HDMI_EDID_VERSION_1_4 = "edid_1_4";
    public static final String HDMI_EDID_VERSION_2_0 = "edid_2_0";
    public static final String HDMI_EDID_VERSION_2_1 = "edid_2_1";
    public static final String HDMI_EDID_VERSION_SEPARATOR = ";";
    private static final String TV_INPUT_SEPARATOR = ":";
    private static final String TV_INPUT_KEY_VALUE_SEPARATOR = ",";

    @Target(ElementType.TYPE_USE)
    @StringDef({HDMI_EDID_VERSION_UNDEFINED, HDMI_EDID_VERSION_AUTO, HDMI_EDID_VERSION_1_4,
            HDMI_EDID_VERSION_2_0, HDMI_EDID_VERSION_2_1})
    @Retention(RetentionPolicy.SOURCE)
    public @interface HdmiEdidVersion {}

    public static void clearEdidVersions(Context context) {
        Map<String, String> edidVersionss = getEdidVersions(context);
        edidVersionss.clear();
        putEdidVersions(context, edidVersionss);
    }

    /**
     * Return current HDMI EDID version of a HDMI inputId
     *
     * @param context Supplies a {@link Context} used to get EDID version.
     * @param inputId Specify TV input by its inputId.
     * @param version Specify HDMI EDID version for the given input.
     */
    public static void setEdidVersion(@NonNull Context context, @NonNull String inputId,
            @HdmiEdidVersion String version) {

        Map<String, String> versions = getEdidVersions(context);
        versions.put(inputId, version);
        putEdidVersions(context, versions);
    }

    /**
     * Return current HDMI EDID version of a HDMI inputId.
     *
     * @param context Supplies a {@link Context} used to get EDID version.
     * @param inputId Specify TV input by its inputId.
     */
    @HdmiEdidVersion
    public static String getEdidVersion(
            @NonNull Context context, @NonNull String inputId) {
        return getEdidVersions(context)
                .getOrDefault(inputId, HDMI_EDID_VERSION_UNDEFINED);
    }

    private static Map<String, @HdmiEdidVersion String> getEdidVersions(Context context) {
        String edidVersionsString = Settings.Secure.getString(
                context.getContentResolver(), TV_INPUT_HDMI_EDID_VERSION);
        Map<String, @HdmiEdidVersion String> map = new HashMap<>();
        if (TextUtils.isEmpty(edidVersionsString)) {
            return map;
        }
        String[] pairs = edidVersionsString.split(TV_INPUT_SEPARATOR);
        for (String pairString : pairs) {
            String[] pair = pairString.split(TV_INPUT_KEY_VALUE_SEPARATOR);
            map.put(Uri.decode(pair[0]), Uri.decode(pair[1]));
        }
        return map;
    }

    private static void putEdidVersions(
            Context context, Map<String, @HdmiEdidVersion String> edidVersions) {
        StringBuilder builder = new StringBuilder();
        boolean firstItem = true;
        for (Map.Entry<String, String> entry : edidVersions.entrySet()) {
            ensureValidField(entry.getKey());
            ensureValidField(entry.getValue());
            if (firstItem) {
                firstItem = false;
            } else {
                builder.append(TV_INPUT_SEPARATOR);
            }
            builder.append(Uri.encode(entry.getKey()));
            builder.append(TV_INPUT_KEY_VALUE_SEPARATOR);
            builder.append(Uri.encode(entry.getValue()));
        }
        Settings.Secure.putString(context.getContentResolver(), TV_INPUT_HDMI_EDID_VERSION,
                builder.toString());
    }

    /**
     * Encode inputs and their corresponding enabled EDID versions into a string for customization.
     * Sample: inputId1,edid_auto:inputId2,edid_1_4;edid_2_0.
     *
     * @param inputIdVersionsMap A map where keys are TV input id and values are lists of EDID
     *                           versions. See {@link HdmiEdidVersion}.
     * @return The encoded string for customization over content provider.
     */
    public static @NonNull String encodeEnabledEdidVersionsForInputs(
            Map<String, List<@HdmiEdidVersion String>> inputIdVersionsMap) {
        if (inputIdVersionsMap == null || inputIdVersionsMap.isEmpty()) {
            return "";
        }

        StringBuilder encodedString = new StringBuilder();
        boolean first = true;
        for (Map.Entry<String, List<String>> entry : inputIdVersionsMap.entrySet()) {
            if (!first) {
                encodedString.append(TV_INPUT_SEPARATOR);
            }
            encodedString.append(entry.getKey()).append(TV_INPUT_KEY_VALUE_SEPARATOR);
            List<String> versions = entry.getValue();
            if (versions != null && !versions.isEmpty()) {
                encodedString.append(String.join(HDMI_EDID_VERSION_SEPARATOR, versions));
            }
            first = false;
        }
        return encodedString.toString();
    }

    /**
     * Get enabled EDID versions for the specific input from encoded configuration string.
     *
     * @param encodedString The encoded string.
     * @param inputId       Specify TV input by its inputId.
     * @return A set of versions for the given input, or an empty set if it is not found.
     */
    public static Set<@HdmiEdidVersion String> getEnabledEdidVersionsForInput(
            @NonNull String encodedString, @NonNull String inputId) {
        Set<String> versions = new HashSet<>();
        if (encodedString.isEmpty() || inputId.isEmpty()) {
            return versions;
        }

        String[] inputVersionPairs = encodedString.split(TV_INPUT_SEPARATOR);
        for (String pair : inputVersionPairs) {
            String[] parts = pair.split(TV_INPUT_KEY_VALUE_SEPARATOR);
            if (parts.length == 2) {
                String currentId = parts[0];
                if (currentId.equals(inputId)) {
                    if (parts[1] != null && !parts[1].isEmpty()) {
                        String[] versionArray = parts[1].split(HDMI_EDID_VERSION_SEPARATOR);
                        for (String version : versionArray) {
                            if (isValidEdidVersion(version)) {
                                versions.add(version);
                            } else {
                                Log.e(TAG,
                                        "The EDID customization for input " + inputId + " "
                                                + "contains unknown version. " + version);
                            }
                        }
                    }
                    return versions;
                }
            } else {
                Log.w(TAG,
                        "invalid key value pair for EDID version customization found. "
                                + "Value: " + pair);
            }
        }
        return versions;
    }

    private static boolean isValidEdidVersion(String version) {
        return version.equals(HDMI_EDID_VERSION_AUTO) || version.equals(HDMI_EDID_VERSION_1_4)
                || version.equals(HDMI_EDID_VERSION_2_0) || version.equals(HDMI_EDID_VERSION_2_1);
    }

    private static boolean isInputStringValid(@NonNull TvInputManager tm, String inputId) {
        return !TextUtils.isEmpty(inputId) && tm.getTvInputInfo(inputId) != null;
    }

    private static void ensureValidField(String value) {
        if (TextUtils.isEmpty(value)) {
            throw new IllegalArgumentException(value + " should not empty ");
        }
    }
}

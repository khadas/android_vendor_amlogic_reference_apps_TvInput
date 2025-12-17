// Copyright 2024 Google Inc. All Rights Reserved.

package com.droidlogic.tvinput.settings;

import android.content.Context;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import androidx.annotation.NonNull;

import java.util.HashMap;
import java.util.Map;

/**
 * Util class for putting or getting to input no signal standby timeout.
 */
public class InputNoSignalStandby {
    private static final String TAG = "InputNoSignalStandby";
    private static final String TV_INPUT_NO_SIGNAL_TIMEOUTS = "tv_input_no_signal_timeouts";
    private static final String TV_INPUT_SEPARATOR = ":";
    private static final String TV_INPUT_KEY_VALUE_SEPARATOR = ",";

    public static void clearNoSignalStandbyTimeouts(Context context) {
        Map<String, String> timeouts = getNoSignalStandbyTimeouts(context);
        timeouts.clear();
        putNoSignalStandbyTimeouts(context, timeouts);
    }

    /**
     * Return the specified input no signal standby timeout.
     *
     * @param context Supplies a {@link Context} used to get the no signal standby timeout.
     * @param inputId Specify TV input by its inputId.
     * @param defaultValue Default timeout if it's not set yet.
     * @param userId The user ID for the stored no signal standby timeout.
     */
    public static int getNoSignalStandbyTimeout(
            @NonNull Context context, @NonNull String inputId, int defaultValue) {
        if (!TextUtils.isEmpty(inputId)) {
            return Integer.parseInt(getNoSignalStandbyTimeouts(context)
                                            .getOrDefault(inputId,
                                                    String.valueOf(defaultValue)));
        } else {
            Log.e(TAG, "Invalid input id " + inputId);
            return -1;
        }
    }

    /**
     * Set the no signal standby timeout for an specified input.
     *
     * @param context Supplies a {@link Context} used to set the no signal standby timeout.
     * @param inputId Specify TV input by its inputId .
     * @param timeout The no signal standby timeout to set.
     * @param userId The user ID for the stored no signal standby timeout.
     */
    public static void setNoSignalStandbyTimeout(
            @NonNull Context context, @NonNull String inputId, int timeout) {
        if (!TextUtils.isEmpty(inputId)) {
            Map<String, String> timeouts = getNoSignalStandbyTimeouts(context);
            if (timeouts.containsKey(inputId)) {
                timeouts.remove(inputId);
            }
            timeouts.put(inputId, String.valueOf(timeout));
            putNoSignalStandbyTimeouts(context, timeouts);
        } else {
            Log.e(TAG,
                    "Invalid input id. Not able to set no signal standby timeout for " + inputId);
        }
    }

    private static Map<String, String> getNoSignalStandbyTimeouts(Context context) {
        String timeoutsString = Settings.Secure.getString(
                context.getContentResolver(), TV_INPUT_NO_SIGNAL_TIMEOUTS);
        Map<String, String> map = new HashMap<>();
        if (TextUtils.isEmpty(timeoutsString)) {
            return map;
        }
        String[] pairs = timeoutsString.split(TV_INPUT_SEPARATOR);
        for (String pairString : pairs) {
            String[] pair = pairString.split(TV_INPUT_KEY_VALUE_SEPARATOR);
            map.put(Uri.decode(pair[0]), Uri.decode(pair[1]));
        }
        return map;
    }

    private static void putNoSignalStandbyTimeouts(
            Context context, Map<String, String> timeouts) {
        StringBuilder builder = new StringBuilder();
        boolean firstItem = true;
        for (Map.Entry<String, String> entry : timeouts.entrySet()) {
            if (firstItem) {
                firstItem = false;
            } else {
                builder.append(TV_INPUT_SEPARATOR);
            }
            builder.append(Uri.encode(entry.getKey()));
            builder.append(TV_INPUT_KEY_VALUE_SEPARATOR);
            builder.append(Uri.encode(entry.getValue()));
        }
        Settings.Secure.putString(context.getContentResolver(), TV_INPUT_NO_SIGNAL_TIMEOUTS,
                builder.toString());
    }
}

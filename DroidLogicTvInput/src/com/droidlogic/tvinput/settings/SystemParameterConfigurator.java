/*
 * Copyright (C) 2025 Amlogic
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Description:
 */

package com.droidlogic.tvinput.settings;

import android.content.Context;
import android.database.ContentObserver;
import android.media.tv.TvInputInfo;
import android.net.Uri;
import android.util.Log;
import android.text.TextUtils;
import android.os.Handler;
import android.os.SystemProperties;
import android.os.StrictMode;
import android.provider.Settings;
import com.droidlogic.app.DataProviderManager;
import com.droidlogic.app.tv.DroidLogicTvUtils;
import com.droidlogic.app.tv.TvControlManager;
import com.droidlogic.app.SystemControlManager;
import com.droidlogic.tvinput.Utils;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import java.util.HashMap;
import java.util.Map;

public class SystemParameterConfigurator {
    private static final String TAG = SystemParameterConfigurator.class.getSimpleName();
    private static volatile SystemParameterConfigurator sInstance;

    private final Context mContext;
    private HDMIEDIDVersionSettingsObserver mHdmiObserver;

    private static final String INPUT_SETTINGS = "vendor.tv.input_settings";

    private static final String TV_INPUT_HDMI_EDID_VERSION = "tv_input_hdmi_edid_version";
    private static final String TV_INPUT_SEPARATOR = ":";
    private static final String TV_INPUT_KEY_VALUE_SEPARATOR = ",";
    private static final String HDMI_EDID_VERSION_1_4 = "edid_1_4";
    private static final String HDMI_EDID_VERSION_2_0 = "edid_2_0";
    private static final String HDMI_EDID_VERSION_2_1 = "edid_2_1";
    private static final String HDMI_EDID_VERSION_AUTO = "edid_auto";

    private static final String PROJECT_INDEX_PATH = "/mnt/vendor/odm_ext/etc/tvconfig/model/Project_index_";

    private final TvControlManager.HdmiPortID[] allPorts = {
            TvControlManager.HdmiPortID.HDMI_PORT_1,
            TvControlManager.HdmiPortID.HDMI_PORT_2,
            TvControlManager.HdmiPortID.HDMI_PORT_3,
            TvControlManager.HdmiPortID.HDMI_PORT_4
    };

    public enum HdmiEdidVersion {
        VERSION_14(HDMI_EDID_VERSION_1_4, 0),
        VERSION_20(HDMI_EDID_VERSION_2_0, 1),
        AUTO(HDMI_EDID_VERSION_AUTO, 2),
        VERSION_21(HDMI_EDID_VERSION_2_1, 3);

        private final String key;
        private final int value;

        HdmiEdidVersion(String key, int value) {
            this.key = key;
            this.value = value;
        }

        public int toInt() { return value; }

        public static HdmiEdidVersion fromKey(String key) {
            for (HdmiEdidVersion version : values()) {
                if (version.key.equals(key)) return version;
            }
            return null;
        }

        public static HdmiEdidVersion fromValue(int value) {
            for (HdmiEdidVersion version : values()) {
                if (version.value == value) return version;
            }
            return null;
        }
    }

    private SystemParameterConfigurator(Context context) {
        mContext = context.getApplicationContext();
    }

    public static SystemParameterConfigurator getInstance(Context context) {
        if (sInstance == null) {
            synchronized (SystemParameterConfigurator.class) {
                if (sInstance == null) {
                    sInstance = new SystemParameterConfigurator(context);
                }
            }
        }
        return sInstance;
    }

    public void readAndApplyAllConfigs(TvInputInfo info) {
        if ("1".equals(SystemProperties.get(INPUT_SETTINGS, "0"))) {
            Log.i(TAG, "vendor.tv.input_settings is true, clearing config");
            SystemControlManager.getInstance().setProperty(INPUT_SETTINGS, "0");
            InputSettings.clearEdidVersions(mContext);
            InputNoSignalStandby.clearNoSignalStandbyTimeouts(mContext);

            StrictMode.ThreadPolicy oldPolicy = StrictMode.getThreadPolicy();
            try {
                StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.LAX);
                DataProviderManager.putIntValue(mContext, "no_signal_standby_timeout", -1);
                DataProviderManager.putIntValue(mContext, "no_operation_standby_timeout", -1);
                DataProviderManager.putIntValue(mContext, "scheduled_standby_timeout", -1);
            } finally {
                StrictMode.setThreadPolicy(oldPolicy);
            }
        }
        applyNoSignalStandbyConfig(info);
        applyHdmiEdidConfig(info);
    }

    // ==================== No Signal Standby ====================
    private void applyNoSignalStandbyConfig(TvInputInfo info) {
        SystemControlManager systemControlManager = SystemControlManager.getInstance();
        String modelName = systemControlManager.getPropertyString("vendor.tv.model_name", "default");
        String configPath = PROJECT_INDEX_PATH + modelName  + ".ini";
        try {
            int deviceId = DroidLogicTvUtils.getDeviceIdFromInputId(info.getId());
            if ((deviceId < 5 || deviceId - 5 >= allPorts.length) && deviceId != 1) {
                Log.w(TAG, "Invalid device id: " + deviceId);
                return;
            }
            if (InputNoSignalStandby.getNoSignalStandbyTimeout(mContext, info.getId(), -2) == -2/*-2 is an invalid value*/) {
                String[] inputKeys = {"DEFAULT_NO_SIGNAL_STANDBY_TIMEOUT_HDMI_1", "DEFAULT_NO_SIGNAL_STANDBY_TIMEOUT_HDMI_2",
                        "DEFAULT_NO_SIGNAL_STANDBY_TIMEOUT_HDMI_3", "DEFAULT_NO_SIGNAL_STANDBY_TIMEOUT_HDMI_4", "DEFAULT_NO_SIGNAL_STANDBY_TIMEOUT_AV_1"};
                int[] timeouts = new int[inputKeys.length];
                for (int i = 0; i < inputKeys.length; i++) {
                    String timeoutStr = getIniFileValue(configPath, "NO_SIGNAL_STANDBY", inputKeys[i]);
                    Log.i(TAG, "applyNoSignalStandbyConfig timeoutStr:" + timeoutStr);
                    if (timeoutStr == null || timeoutStr.isEmpty()) {
                        Log.w(TAG, "Invalid timeoutStr: " + timeoutStr);
                        return;
                    }
                    timeouts[i] = Integer.parseInt(timeoutStr);
                }
                switch (deviceId) {
                    case DroidLogicTvUtils.DEVICE_ID_HDMI1:
                        InputNoSignalStandby.setNoSignalStandbyTimeout(mContext, info.getId(), timeouts[0]);
                        break;
                    case DroidLogicTvUtils.DEVICE_ID_HDMI2:
                        InputNoSignalStandby.setNoSignalStandbyTimeout(mContext, info.getId(), timeouts[1]);
                        break;
                    case DroidLogicTvUtils.DEVICE_ID_HDMI3:
                        InputNoSignalStandby.setNoSignalStandbyTimeout(mContext, info.getId(), timeouts[2]);
                        break;
                    case DroidLogicTvUtils.DEVICE_ID_HDMI4:
                        InputNoSignalStandby.setNoSignalStandbyTimeout(mContext, info.getId(), timeouts[3]);
                        break;
                    case DroidLogicTvUtils.DEVICE_ID_AV1:
                        InputNoSignalStandby.setNoSignalStandbyTimeout(mContext, info.getId(), timeouts[4]);
                        break;
                    default:
                        break;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "applyNoSignalStandbyConfig Exception : " + e);
        }
    }

    // ==================== HDMI EDID ====================

    private void applyHdmiEdidConfig(TvInputInfo info) {
        int hdmiDeviceId = DroidLogicTvUtils.getDeviceIdFromInputId(info.getId());
        if (hdmiDeviceId < 5 || hdmiDeviceId - 5 >= allPorts.length) {
            Log.w(TAG, "Invalid HDMI device id: " + hdmiDeviceId);
            return;
        }

        String savedEdidVersion = InputSettings.getEdidVersion(mContext, info.getId());
        HdmiEdidVersion savedEdid = HdmiEdidVersion.fromKey(savedEdidVersion);
        int actualEdidValue = TvControlManager.getInstance().GetHdmiEdidVersion(allPorts[hdmiDeviceId - 5]);

        if (savedEdid == null) {
            HdmiEdidVersion actualEdid = HdmiEdidVersion.fromValue(actualEdidValue);
            if (actualEdid != null) {
                Log.i(TAG, "Update EDID version for inputId=" + info.getId()
                        + " from " + savedEdidVersion + " to " + actualEdid.key);
                InputSettings.setEdidVersion(mContext, info.getId(), actualEdid.key);
            } else {
                Log.w(TAG, "Unknown EDID version value: " + actualEdidValue);
            }
        }
    }

    // ==================== Observer ====================
    public void registerObserver() {
        if (Utils.isGtvEnabled(mContext) && mHdmiObserver == null) {
            mHdmiObserver = new HDMIEDIDVersionSettingsObserver(new Handler());
            Uri uri = Settings.Secure.getUriFor(TV_INPUT_HDMI_EDID_VERSION);
            mContext.getContentResolver().registerContentObserver(uri, false, mHdmiObserver);
        }
    }

    public void unregisterObserver() {
        if (mHdmiObserver != null) {
            mContext.getContentResolver().unregisterContentObserver(mHdmiObserver);
            mHdmiObserver = null;
        }
    }

    private class HDMIEDIDVersionSettingsObserver extends ContentObserver {
        public HDMIEDIDVersionSettingsObserver(Handler handler) {
            super(handler);
        }

        @Override
        public void onChange(boolean selfChange, Uri uri) {
            super.onChange(selfChange, uri);
            if (Utils.isGtvEnabled(mContext)) {
                updateHdmiEdidVersionFromSettings();
            }
        }
    }

    protected void updateHdmiEdidVersionFromSettings() {
        String edidString = Settings.Secure.getString(
                mContext.getContentResolver(),
                TV_INPUT_HDMI_EDID_VERSION
        );
        Log.i(TAG, "updateHdmiEdidVersionFromSettings  edidString: " + edidString);
        if (TextUtils.isEmpty(edidString)) return;

        Map<String, String> edidMap = parseHdmiEdidString(edidString);
        applyHdmiEdidMap(edidMap);
    }

    private Map<String, String> parseHdmiEdidString(String edidString) {
        Map<String, String> map = new HashMap<>();
        String[] pairs = edidString.split(TV_INPUT_SEPARATOR);
        for (String pairStr : pairs) {
            String[] pair = pairStr.split(TV_INPUT_KEY_VALUE_SEPARATOR);
            if (pair.length == 2) {
                map.put(Uri.decode(pair[0]), Uri.decode(pair[1]));
            }
        }
        return map;
    }

    private void applyHdmiEdidMap(Map<String, String> edidMap) {
        for (Map.Entry<String, String> entry : edidMap.entrySet()) {
            String inputId = entry.getKey();
            String edidVersionStr = entry.getValue();
            int hdmiDevice = DroidLogicTvUtils.getDeviceIdFromInputId(inputId);

            HdmiEdidVersion version = HdmiEdidVersion.fromKey(edidVersionStr);
            if (version == null) continue;

            TvControlManager.HdmiEdidVer tvVersion = TvControlManager.HdmiEdidVer.valueOfVal(version.toInt());

            if (TvControlManager.getInstance().GetHdmiEdidVersion(allPorts[hdmiDevice - 5]) != version.toInt()) {
                TvControlManager.getInstance().SetHdmiEdidVersion(allPorts[hdmiDevice - 5], tvVersion);
                TvControlManager.getInstance().SaveHdmiEdidVersion(allPorts[hdmiDevice - 5], tvVersion);
            }
        }
    }

   private String getIniFileValue(String path, String section, String key)
           throws NoSuchMethodException, InvocationTargetException, IllegalAccessException {
       Object systemControl = SystemControlManager.getInstance();
       Method iniFileValue = systemControl.getClass().getMethod("getIniFileValue", String.class, String.class, String.class);
       return (String) iniFileValue.invoke(path, section, key);
   }
}

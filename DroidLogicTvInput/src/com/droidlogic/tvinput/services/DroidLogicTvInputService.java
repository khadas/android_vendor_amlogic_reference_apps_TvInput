/*
 * Copyright (c) 2014 Amlogic, Inc. All rights reserved.
 *
 * This source code is subject to the terms and conditions defined in the
 * file 'LICENSE' which is part of this source code package.
 *
 * Description: JAVA file
 */

package com.droidlogic.tvinput.services;

import java.io.IOException;
import java.util.List;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.Collections;
import java.util.Comparator;

import com.droidlogic.app.DroidAudioManager;
import com.droidlogic.app.tv.ChannelInfo;
import com.droidlogic.app.tv.DroidLogicHdmiCecManager;
import com.droidlogic.app.tv.DroidLogicTvUtils;
import com.droidlogic.app.tv.InputChangeAdapter;
import com.droidlogic.app.tv.TvControlManager;
import com.droidlogic.app.tv.TvInSignalInfo;
import com.droidlogic.app.SystemControlManager;
import com.droidlogic.app.tv.TvScanConfig;
import com.droidlogic.app.tv.TvStoreManager;
import com.droidlogic.app.DataProviderManager;

import android.widget.Toast;
import android.provider.Settings;
import android.content.Context;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.NameNotFoundException;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Icon;
import android.media.tv.TvInputHardwareInfo;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.media.tv.TvInputService;
import android.media.tv.TvStreamConfig;
import android.media.tv.TvInputManager.Hardware;
import android.media.tv.TvInputManager.HardwareCallback;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.RemoteException;
import android.util.Log;
import android.util.SparseArray;
import android.media.tv.TvContract.Channels;
import android.view.Surface;
import android.net.Uri;
//import com.android.internal.os.SomeArgs;
import android.os.Handler;
import android.os.Message;
import android.os.SystemClock;
import android.hardware.hdmi.HdmiControlManager;
import android.provider.Settings.Global;
import android.hardware.hdmi.HdmiDeviceInfo;
import java.util.HashMap;
import java.util.concurrent.Executor;

import com.droidlogic.tvinput.settings.SystemParameterConfigurator;
import org.xmlpull.v1.XmlPullParserException;
import org.droidlogic.dtvkit.DtvKitController;

import android.content.IntentFilter;
import android.content.BroadcastReceiver;
import android.provider.Settings.Secure;
import android.content.ContentResolver;
import android.media.MediaCodec;
import android.media.AudioManager;
import android.text.TextUtils;
import android.os.UserHandle;
import com.droidlogic.tvinput.Utils;
import com.droidlogic.tvinput.R;

import vendor.amlogic.hardware.hdmi.inputswitch.HdmiInputSwitchClient;
import vendor.amlogic.hardware.hdmi.inputswitch.IHdmiInputSwitchCallback;

import java.util.Arrays;
import java.util.Map;


public abstract class DroidLogicTvInputService extends TvInputService implements
        TvInSignalInfo.SigInfoChangeListener, TvControlManager.StorDBEventListener,
        TvControlManager.ScanningFrameStableListener, TvControlManager.StatusSourceConnectListener,
        TvControlManager.QmsEventListener, TvControlManager.AllmEventListener {
    protected final String TAG = getClass().getSimpleName();
    private static final boolean DEBUG = Log.isLoggable("HDMI", Log.DEBUG);

    private SparseArray<TvInputInfo> mInfoList = new SparseArray<>();

    private TvInputBaseSession mSession;
    private String mCurrentInputId;
    public Hardware mHardware;
    public TvStreamConfig[] mConfigs;
    private final Object mHardwareLock = new Object();
    private int mDeviceId = -1;
    private int mSourceType = DroidLogicTvUtils.SOURCE_TYPE_OTHER;
    private String mChildClassName;
    private SurfaceHandler mSessionHandler;
    private static final int MSG_DO_TUNE = 0;
    private static final int MSG_DO_RELEASE = 1;
    private static final int MSG_DO_SET_SURFACE = 3;
    private static final int MSG_HIDE_QMS_FPS_TEXT = 4;

    private static final String HDMI_CONTROL_ENABLED = "hdmi_control_enabled";
    private static final int ENABLED = 1;
    private static final int DISABLED = 0;

    private static int mSelectPort = -1;
    private static String ACCESSIBILITY_CAPTIONING_PRESET = "accessibility_captioning_preset";
    public static final String TV_LAST_USED_INPUT_ID = "tv_last_used_input_id";
    public static final String NON_EXTERNAL_INPUT = "";
    protected Surface mSurface;
    protected boolean isPlayingATVInDTVMode = false;
    protected int ACTION_FAILED = -1;
    protected int ACTION_SUCCESS = 1;
    protected int ACTION_PENDING = 0;

    private Context mContext;
    private int mCurrentSessionId = 0;

    private TvInputManager mTvInputManager;
    private TvControlManager mTvControlManager;
    private SystemControlManager mSystemControlManager;
    private TvStoreManager mTvStoreManager;
    private PendingTuneEvent mPendingTune = new PendingTuneEvent();
    private ContentResolver mContentResolver;
    private MediaCodec mMediaCodec1;
    private MediaCodec mMediaCodec2;
    private MediaCodec mMediaCodec3;
    private DroidAudioManager mDroidAudioManager;
    private static int mCurrentUserId = 0;//UserHandle.USER_SYSTEM
    protected boolean mIsPip = false;
    private AudioManager mAudioManager;

    private Handler mHandler = new Handler();
    private boolean isTunerFramework;
    private boolean mFirstSetSurface = true;

    private static long sLastToastTime = 0;

    private HardwareCallback mHardwareCallback = new HardwareCallback(){
        @Override
        public void onReleased() {
            if (DEBUG)
                Log.d(TAG, "onReleased");

            mHardware = null;
        }

        @Override
        public void onStreamConfigChanged(TvStreamConfig[] configs) {
            if (DEBUG)
                Log.d(TAG, "onStreamConfigChanged");

            synchronized (mHardwareLock) {
                if (configs != null && configs.length == 1) {
                    Log.d(TAG, "onStreamConfigChanged configs = " + configs[0].toString() + "is not available");
                    mConfigs = new TvStreamConfig[0]; //Restore to default
                } else {
                    mConfigs = configs;
                }

                if (DEBUG && mConfigs != null)
                    Log.d(TAG, "mConfigs.length:"+mConfigs.length);
                else
                    Log.d(TAG, "mConfigs = null");

                if (mHardware != null && mConfigs != null) {
                    if (mConfigs.length == 0) {
                        mHardware.setSurface(null, null);
                        /*SystemControlManager mSystemControlManager = new SystemControlManager(mContext);
                        mSystemControlManager.SetCurrentSourceInputInfo(SystemControlManager.SourceInput.values()[mDeviceId]);
                        if (mSession != null) {
                            Log.d(TAG, " Plug out & Input is not connected,show overlay infomations");
                            mSession.notifyVideoUnavailable(TvInputManager.VIDEO_UNAVAILABLE_REASON_WEAK_SIGNAL);
                        }*/
                    } else if (mSurface != null) {
                        Log.d(TAG, "open source");
                        //createDecoder();
                        //decoderRelease();
                        if (mIsPip || isATVSource()) {
                            if (mConfigs.length >= 2) {
                                mHardware.setSurface(mSurface, mConfigs[1]);
                            } else {
                                Log.e(TAG, "mConfigs only one");
                            }
                        } else {
                            mHardware.setSurface(mSurface, mConfigs[0]);
                        }
                    }
                    if (mPendingTune.hasPendingEventToProcess(mSession.mId)) {
                        doTune(mPendingTune.mUri, mPendingTune.mSessionId);
                        mPendingTune.reset();
                    }
                } else {
                    if (DEBUG)
                        Log.d(TAG, "Hardware or config is not prepared ,discard processing it");
                }
            }
        }
    };

    private IHdmiInputSwitchCallback mHdmiCallback = new IHdmiInputSwitchCallback.Stub() {
        @Override
        public String getInterfaceHash() throws android.os.RemoteException {
            return IHdmiInputSwitchCallback.HASH;
        }

        @Override
        public int getInterfaceVersion() throws android.os.RemoteException {
            return 1;
        }

        @Override
        public void onBoardConnectEvent(boolean connected) throws RemoteException {
            if (DEBUG)
                Log.d(TAG, "onBoardConnectEvent, BoardConnect status changed: " + connected);
        }

        @Override
        public void onHotplugEvent(boolean connected, int portId) throws RemoteException {
            Log.d(TAG, "onHotplugEvent, Port " + portId + " hotplug status changed: " + connected + " mDeviceId: " + mDeviceId);
            if ((portId == mDeviceId - DroidLogicTvUtils.DEVICE_ID_HDMI1 + 1)
                || (mDeviceId == DroidLogicTvUtils.DEVICE_ID_HDMI1 && portId == 4)) {
                synchronized (mHardwareLock) {
                    if (!connected) {
                        if (mSessionHandler != null && mSession != null) {
                            mSessionHandler.post(()->mSession.notifyVideoUnavailable(TvInputManager.VIDEO_UNAVAILABLE_REASON_UNKNOWN));
                        } else {
                            Log.d(TAG, "mSessionHandler or mSession is null");
                        }
                        if (mHardware != null) {
                            mHardware.setSurface(null, null);
                        } else {
                            Log.d(TAG, "mHardware is null");
                        }
                    } else {
                        if (mSurface != null) {
                            if (mConfigs.length == 0) {
                                Log.d(TAG, "mConfigs is null");
                            } else if (mIsPip) {
                                if (mConfigs.length >= 2) {
                                    mHardware.setSurface(mSurface, mConfigs[1]);
                                } else {
                                    Log.e(TAG, "mConfigs only one");
                                }
                            } else {
                                mHardware.setSurface(mSurface, mConfigs[0]);
                            }
                        } else {
                            Log.d(TAG, "mSurface is null");
                        }
                    }
                }
            }
        }
    };

    private void setupHdmiCallback(boolean register) {
        boolean supportHDMIInputSwitch = false;
        if (!checkHDMISwitchSupport()) {
            Log.d(TAG, "checkHDMISwitchSupport: not support");
            return;
        }

        try {
            supportHDMIInputSwitch = HdmiInputSwitchClient.getInstance().isSupported();
        } catch (RemoteException | RuntimeException e) {
            Log.d(TAG, "check HDMIInputSwitch support failed, reason=" + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
        if (!supportHDMIInputSwitch) {
            Log.d(TAG, "HDMIInputSwitch not support");
            return;
        }

        Log.d(TAG, "setupHdmiCallback - " + register);
        if (register) {
            try {
                HdmiInputSwitchClient.getInstance().registerCallback(mHdmiCallback);
            } catch (RemoteException | RuntimeException e) {
                Log.d(TAG, "registerCallback failed, reason=" + e.getClass().getSimpleName() + ": " + e.getMessage());
            }
        } else {
            try {
                HdmiInputSwitchClient.getInstance().unregisterCallback(mHdmiCallback);
            } catch (RemoteException | RuntimeException e) {
                Log.d(TAG, "unregisterCallback failed, reason=" + e.getClass().getSimpleName() + ": " + e.getMessage());
            }
        }
    }

    private boolean checkHDMISwitchSupport() {
        int hdmi_ext = 0;
        if (mSystemControlManager != null) {
            hdmi_ext = mSystemControlManager.getPropertyInt("vendor.tv.hdmi.port.extension.en", 0);
        }

        Log.d(TAG, "checkHDMISwitchSupport:" + hdmi_ext);
        return hdmi_ext == 1 ? true : false;
    }

    private boolean checkHDMISwitchBoardStatus(int port) {
        int hdmi_ext = 0;
        if (mSystemControlManager != null) {
            hdmi_ext = mSystemControlManager.getPropertyInt("vendor.tv.hdmi.port.extension.plugin", 0);
        }

        Log.d(TAG, "checkHDMISwitchBoardStatus:" + hdmi_ext);
        return hdmi_ext == 1 ? true : false;
    }

    public class CallbackExecutor implements Executor {
        @Override
        public void execute(Runnable r) {
            r.run();
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        mTvInputManager = (TvInputManager)this.getSystemService(Context.TV_INPUT_SERVICE);
        mSystemControlManager = SystemControlManager.getInstance();
        mTvControlManager = TvControlManager.getInstance();
        mContentResolver = this.getContentResolver();
        initTvPlaySetting();
        mDroidAudioManager = DroidAudioManager.getInstance(getApplicationContext());
        mAudioManager = (AudioManager) getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
        isTunerFramework = mSystemControlManager.getPropertyBoolean("vendor.tv.dtv.tuner.framework.enable", false);
        if (isTunerFramework) {
            DtvKitController.getInstance(this);
        }
    }

    /**
     * inputId should get from subclass which must invoke {@link super#onCreateSession(String)}
     */
    @Override
    public Session onCreateSession(String inputId) {
        registerInput(inputId);
        return null;
    }

    public void registerInput(String inputId) {
        Log.d(TAG, "register Input:"+inputId);
        mContext = getApplicationContext();
        mCurrentInputId = inputId;
        if (mSessionHandler == null)
            mSessionHandler = new SurfaceHandler();
    }

    public abstract String getDeviceClassName();

    public abstract int getDeviceSourceType();

    protected void initInputService(int sourceType, String className) {
        mSourceType = sourceType;
        mChildClassName = className;
    }

    protected void acquireHardware(TvInputInfo info){
        if (mHardware != null) {
            if (mSession != null) {
                mSession.setHardware(mHardware);
            }
            return;
        }
        CallbackExecutor executor = new CallbackExecutor();
        mDeviceId = getHardwareDeviceId(info.getId());
        mCurrentInputId = info.getId();
        mHardware = mTvInputManager.acquireTvInputHardware(mDeviceId, info, null, TvInputService.PRIORITY_HINT_USE_CASE_TYPE_BACKGROUND, executor, mHardwareCallback);
        if (mHardware != null) {
            mHardware.setStreamVolume(1.0f);
        }
        if (mSession != null) {
            mSession.setHardware(mHardware);
        }
        Log.d(TAG, "acquireHardware mDeviceId="+mDeviceId+",  mCurrentInputId="+mCurrentInputId+", mHardware: " + mHardware);
    }

    protected void releaseHardware(){
        Log.d(TAG, "releaseHardware , mHardware: " + mHardware);
        if (mHardware != null && mDeviceId != -1) {
            mTvInputManager.releaseTvInputHardware(mDeviceId, mHardware);
            mHardware = null;
            mConfigs = null;
        }
        if (mSession != null) {
            mSession.setHardware(null);
        }
    }

    /**
     * get session has been created by {@code onCreateSession}, and input id of session.
     * @param session {@link HdmiInputSession} or {@link AVInputSession}
     */
    protected void registerInputSession(TvInputBaseSession session) {
        mSession = session;
        if (session == null) {
            mTvControlManager.removeSourceConnectListener(this);
            mTvControlManager.removeSigInfoChangeListener(this);
            setupHdmiCallback(false);
            mIsPip = false;
            return;
        }
        mCurrentSessionId = session.mId;
        Log.d(TAG, "registerInputSession:  inputId="+mCurrentInputId+  " sessioniId=" + session.mId);

        if (mCurrentInputId != null) {
            final TvInputInfo currentinfo = mTvInputManager.getTvInputInfo(mCurrentInputId);
            if (currentinfo != null && currentinfo.getType() == TvInputInfo.TYPE_TUNER) {
                initTvStoreManager();
                resetScanStoreListener();
            }
        }

        mTvControlManager.SetSigInfoChangeListener(this);
        mTvControlManager.SetSourceConnectListener(this);
        mTvControlManager.setScanningFrameStableListener(this);
        mTvControlManager.setQmsListener(this);
        mTvControlManager.setAllmListener(this);
        setupHdmiCallback(true);
    }

    /**
     * update {@code mInfoList} when hardware device is added or removed.
     * @param hInfo {@linkHardwareInfo} get from HAL.
     * @param info {@link TvInputInfo} will be added or removed.
     * @param isRemoved {@code true} if you want to remove info. {@code false} otherwise.
     */
    protected void updateInfoListIfNeededLocked(TvInputHardwareInfo hInfo,
            TvInputInfo info, boolean isRemoved) {
        updateInfoListIfNeededLocked(hInfo.getDeviceId(), info, isRemoved);
    }

    protected void updateInfoListIfNeededLocked(int id, TvInputInfo info,
            boolean isRemoved) {
        if (isRemoved) {
            mInfoList.remove(id);
        } else {
            mInfoList.put(id, info);
        }

        if (DEBUG) {
            for (int i = 0; i < mInfoList.size(); i++) {
                Log.d(TAG, "size of mInfoList NO." + i + ":" + mInfoList.get(mInfoList.keyAt(i)));
            }
        }
    }

    protected boolean hasInfoExisted(TvInputHardwareInfo hInfo) {
        return mInfoList.get(hInfo.getDeviceId()) == null ? false : true;
    }

    protected TvInputInfo getTvInputInfo(TvInputHardwareInfo hardwareInfo) {
        return mInfoList.get(hardwareInfo.getDeviceId());
    }

    protected TvInputInfo getTvInputInfo(int devId) {
        return mInfoList.get(devId);
    }

    protected int getHardwareDeviceId(String input_id) {
        int id = 0;
        TvInputInfo info = null;
        String parentId = null;
        for (int i = 0; i < mInfoList.size(); i++) {
            if (input_id.equals(mInfoList.valueAt(i).getId())) {
                info = mInfoList.valueAt(i);
                id = mInfoList.keyAt(i);
                break;
            }
        }
        if (id > DroidLogicTvUtils.DEVICE_ID_OFFSET) {
            parentId = info.getParentId();
            Log.d(TAG, input_id + "'s parentId: " + parentId);
            for (int i = 0; i < mInfoList.size(); i++) {
                if (parentId != null && parentId.equals(mInfoList.valueAt(i).getId())) {
                    id = mInfoList.keyAt(i);
                    break;
                }
            }
        }
        if (DEBUG)
            Log.d(TAG, "device id is " + id);
        return id;
    }

    protected String getTvInputInfoLabel(int device_id) {
        String label = null;
        switch (device_id) {
        case DroidLogicTvUtils.DEVICE_ID_ATV:
            label = ChannelInfo.LABEL_ATV;
            break;
        case DroidLogicTvUtils.DEVICE_ID_DTV:
            label = ChannelInfo.LABEL_DTV;
            break;
        case DroidLogicTvUtils.DEVICE_ID_AV1:
            label = ChannelInfo.LABEL_COMPOSITE;
            break;
        case DroidLogicTvUtils.DEVICE_ID_AV2:
            label = ChannelInfo.LABEL_COMPOSITE;
            break;
        case DroidLogicTvUtils.DEVICE_ID_HDMI1:
            label = ChannelInfo.LABEL_HDMI1;
            break;
        case DroidLogicTvUtils.DEVICE_ID_HDMI2:
            label = ChannelInfo.LABEL_HDMI2;
            break;
        case DroidLogicTvUtils.DEVICE_ID_HDMI3:
            label = ChannelInfo.LABEL_HDMI3;
            break;
        case DroidLogicTvUtils.DEVICE_ID_HDMI4:
            label = ChannelInfo.LABEL_HDMI4;
            break;
        case DroidLogicTvUtils.DEVICE_ID_SPDIF:
            label = ChannelInfo.LABEL_SPDIF;
            break;
        case DroidLogicTvUtils.DEVICE_ID_ADTV:
            if (Utils.isGtvEnabled(this)) {
                label = ChannelInfo.LABEL_ADTV_PANEL_TV;
            } else {
                label = ChannelInfo.LABEL_ADTV;
            }
            break;
        case DroidLogicTvUtils.DEVICE_ID_AUX:
            label = ChannelInfo.LABEL_AUX;
            break;
        case DroidLogicTvUtils.DEVICE_ID_ARC:
            label = ChannelInfo.LABEL_ARC;
            break;
        default:
            break;
        }
        return label;
    }

    protected ResolveInfo getResolveInfo(String cls_name) {
        if (TextUtils.isEmpty(cls_name))
            return null;
        ResolveInfo ret_ri = null;
        PackageManager pm = getApplicationContext().getPackageManager();
        List<ResolveInfo> services = pm.queryIntentServices(
                new Intent(TvInputService.SERVICE_INTERFACE),
                PackageManager.GET_SERVICES | PackageManager.GET_META_DATA);

        for (ResolveInfo ri : services) {
            ServiceInfo si = ri.serviceInfo;
            if (!android.Manifest.permission.BIND_TV_INPUT.equals(si.permission)) {
                continue;
            }

            if (DEBUG)
                Log.d(TAG, "cls_name = " + cls_name + ", si.name = " + si.name);

            if (cls_name.equals(si.name)) {
                ret_ri = ri;
                break;
            }
        }
        return ret_ri;
    }

    protected void stopTv() {
        Log.d(TAG, "stop tv, mCurrentInputId =" + mCurrentInputId);
        mTvControlManager.StopTv();
    }

    protected void releasePlayer() {
    }

    private String getInfoLabel() {
        final TvInputInfo tvinputinfo = mTvInputManager.getTvInputInfo(mCurrentInputId);
        String label = null;
        if (tvinputinfo != null) {
            label = tvinputinfo.loadLabel(this).toString();
        }
        return label;
    }

    @Override
    public void onSigChange(TvInSignalInfo signal_info) {
        TvInSignalInfo.SignalStatus status = signal_info.sigStatus;

        if (DEBUG)
            Log.d(TAG, "onSigChange: " + status.ordinal() + ", "+ status.toString());
        if (mSession == null) {
            Log.w(TAG, "mSession is null ,discard this signal!");
            return;
        }
        if ((signal_info.isPiP == 1) != mIsPip) {
            return;
        }
        onSigChanged(signal_info);
        if (status == TvInSignalInfo.SignalStatus.TVIN_SIG_STATUS_NOSIG
                || status == TvInSignalInfo.SignalStatus.TVIN_SIG_STATUS_NULL
                || status == TvInSignalInfo.SignalStatus.TVIN_SIG_STATUS_NOTSUP) {
            Log.d(TAG, "onSigChange-nosignal");
            mSession.notifyVideoUnavailable(TvInputManager.VIDEO_UNAVAILABLE_REASON_UNKNOWN);
        } else if (status == TvInSignalInfo.SignalStatus.TVIN_SIG_STATUS_STABLE) {
            int device_id = mSession.getDeviceId();
            if ((mTvControlManager.GetCurrentSourceInput() != DroidLogicTvUtils.DEVICE_ID_DTV)
                || (signal_info.reserved == 1))
                mSession.notifyVideoAvailable();

            String[] strings;
            Bundle bundle = new Bundle();
            switch (device_id) {
            case DroidLogicTvUtils.DEVICE_ID_HDMI1:
            case DroidLogicTvUtils.DEVICE_ID_HDMI2:
            case DroidLogicTvUtils.DEVICE_ID_HDMI3:
            case DroidLogicTvUtils.DEVICE_ID_HDMI4:
                if (DEBUG)
                    Log.d(TAG, "signal_info.fmt.toString() for hdmi=" + signal_info.sigFmt.toString());

                strings = signal_info.sigFmt.toString().split("_");
                TvInSignalInfo.SignalFmt fmt = signal_info.sigFmt;
                if (fmt == TvInSignalInfo.SignalFmt.TVIN_SIG_FMT_HDMI_1440X480I_60HZ
                        || fmt == TvInSignalInfo.SignalFmt.TVIN_SIG_FMT_HDMI_1440X480I_120HZ
                        || fmt == TvInSignalInfo.SignalFmt.TVIN_SIG_FMT_HDMI_1440X480I_240HZ
                        || fmt == TvInSignalInfo.SignalFmt.TVIN_SIG_FMT_HDMI_2880X480I_60HZ
                        || fmt == TvInSignalInfo.SignalFmt.TVIN_SIG_FMT_HDMI_2880X480I_60HZ) {
                    strings[4] = "480I";
                } else if (fmt == TvInSignalInfo.SignalFmt.TVIN_SIG_FMT_HDMI_1440X576I_50HZ
                        || fmt == TvInSignalInfo.SignalFmt.TVIN_SIG_FMT_HDMI_1440X576I_100HZ
                        || fmt == TvInSignalInfo.SignalFmt.TVIN_SIG_FMT_HDMI_1440X576I_200HZ) {
                    strings[4] = "576I";
                }

                bundle.putInt(DroidLogicTvUtils.SIG_INFO_TYPE, DroidLogicTvUtils.SIG_INFO_TYPE_HDMI);
                bundle.putString(DroidLogicTvUtils.SIG_INFO_LABEL, getInfoLabel());
                if (strings != null && strings.length <= 4) {
                    Log.d(TAG, "invalid signal");
                    bundle.putString(DroidLogicTvUtils.SIG_INFO_ARGS, " ");
                } else if (mTvControlManager.IsDviSignal()) {
                    Log.d(TAG, "dvi signal");
                    bundle.putString(DroidLogicTvUtils.SIG_INFO_ARGS, "DVI "+strings[4]
                            + "_" + signal_info.reserved + "HZ");
                    mSession.setParameters("audio=linein");
                    if (Utils.isGtvEnabled(mContext) && isHdmiDeviceId(mDeviceId)) {
                        mSession.updatePassthroughInputSignalInfo(strings[4], signal_info.reserved);
                    }
                } else {
                    Log.d(TAG, "hdmi signal");
                    bundle.putString(DroidLogicTvUtils.SIG_INFO_ARGS, strings[4]
                            + "_" + signal_info.reserved + "HZ");
                    mSession.setParameters("audio=hdmi");
                    if (Utils.isGtvEnabled(mContext) && isHdmiDeviceId(mDeviceId)) {
                        mSession.updatePassthroughInputSignalInfo(strings[4], signal_info.reserved);
                    }
                }

                long now = System.currentTimeMillis();
                if ((now - sLastToastTime > 5000) && mTvControlManager.IsAllmInfo()) {
                    Log.d(TAG, "Toast allm info");
                    Toast.makeText(DroidLogicTvInputService.this, DroidLogicTvUtils.ALLM_INFO_DISPLAY, Toast.LENGTH_SHORT).show();
                    sLastToastTime = now;
                }

                mSession.notifySessionEvent(DroidLogicTvUtils.SIG_INFO_EVENT, bundle);
                break;
            case DroidLogicTvUtils.DEVICE_ID_AV1:
            case DroidLogicTvUtils.DEVICE_ID_AV2:
                if (DEBUG)
                    Log.d(TAG, "tmpInfo.fmt.toString() for av=" + signal_info.sigFmt.toString());

                strings = signal_info.sigFmt.toString().split("_");
                bundle.putInt(DroidLogicTvUtils.SIG_INFO_TYPE, DroidLogicTvUtils.SIG_INFO_TYPE_AV);
                bundle.putString(DroidLogicTvUtils.SIG_INFO_LABEL, getInfoLabel());
                if (strings != null && strings.length <= 4)
                    bundle.putString(DroidLogicTvUtils.SIG_INFO_ARGS, "");
                else
                    bundle.putString(DroidLogicTvUtils.SIG_INFO_ARGS, strings[4]);
                mSession.notifySessionEvent(DroidLogicTvUtils.SIG_INFO_EVENT, bundle);
                break;
            case DroidLogicTvUtils.DEVICE_ID_ATV:
                if (DEBUG)
                    Log.d(TAG, "tmpInfo.fmt.toString() for atv=" + signal_info.sigFmt.toString());

                mSession.notifySessionEvent(DroidLogicTvUtils.SIG_INFO_EVENT, null);
                break;
            case DroidLogicTvUtils.DEVICE_ID_DTV:
                if (DEBUG)
                    Log.d(TAG, "tmpInfo.fmt.toString() for dtv=" + signal_info.sigFmt.toString());

                mSession.notifySessionEvent(DroidLogicTvUtils.SIG_INFO_EVENT, null);
                break;
            case DroidLogicTvUtils.DEVICE_ID_SPDIF:
                if (DEBUG)
                    Log.d(TAG, "onSigChange: notifyVideoUnavailable(VIDEO_UNAVAILABLE_REASON_AUDIO_ONLY)");

                mSession.notifyVideoUnavailable(TvInputManager.VIDEO_UNAVAILABLE_REASON_AUDIO_ONLY);
            default:
                break;
            }
        }
    }

    public void onSigChanged(TvInSignalInfo signal_info) { }

    @Override
    public void onSourceConnectChange(TvControlManager.SourceInput source, int connectionState) {
        if (DEBUG)
            Log.d(TAG, "onSourceConnectChange:  source=" + source.toInt() + " connectionState=" + connectionState);

        if (mSession == null) {
            Log.w(TAG, "mSession is null ,discard onSourceConnectChange!");
            return;
        }

        if (mDeviceId == source.toInt() && connectionState == TvInSignalInfo.SOURCE_DISCONNECTED) {
            mSession.notifyVideoUnavailable(TvInputManager.VIDEO_UNAVAILABLE_REASON_UNKNOWN);
        }
    }

    @Override
    public void onEvent(TvControlManager.QmsEvent ev) {
        if (isHdmiDeviceId(mDeviceId)) {
            Log.i(TAG,"QmsEvent " + "ev.qms_plus ="+ ev.qms_plus +" ev.qms_en = " + ev.qms_en + " ev.qms_base_fps " + ev.qms_base_fps + " ev.qms_fps " + ev.qms_fps);

            String qms_message = null;
            if ( ev.qms_plus == 1) {
                qms_message = "QMS+";
            } else {
                double qms_fps = (double) ev.qms_fps / 1000;
                double qms_base_fps = (double) ev.qms_base_fps / 1000;
                if (ev.qms_en == 1) {
                    qms_message = "QMS " + (qms_fps % 1 == 0 ? String.valueOf((int) qms_fps) :  String.valueOf(qms_fps));
                } else {
                    qms_message = qms_base_fps % 1 == 0 ?  String.valueOf((int) qms_base_fps) : String.valueOf(qms_base_fps);
                }
            }

            if (mSession.mOverlayView != null) {
                mSession.mOverlayView.setQmsFpsText(qms_message);
                mSession.mOverlayView.setQmsFpsTextVisibility(true);
                mSessionHandler.removeMessages(MSG_HIDE_QMS_FPS_TEXT);
                mSessionHandler.sendEmptyMessageDelayed(MSG_HIDE_QMS_FPS_TEXT, 5000);
            }
        }
    }

    @Override
    public void onAllmEvent(TvControlManager.AllmEvent ev) {
        if (isHdmiDeviceId(mDeviceId)) {
            Log.i(TAG,"AllmEvent ev.allmEnable ="+ ev.allmEnable);

            long now = System.currentTimeMillis();
            if ((now - sLastToastTime > 5000) && ev.allmEnable == 1) {
                Log.d(TAG, "Toast allm info");
                Toast.makeText(DroidLogicTvInputService.this, DroidLogicTvUtils.ALLM_INFO_DISPLAY, Toast.LENGTH_SHORT).show();
                sLastToastTime = now;
            }
        }
    }

    @Override
    public void StorDBonEvent(TvControlManager.ScannerEvent event) {
        if (mTvStoreManager != null) {
            mTvStoreManager.onStoreEvent(event);
        } else {
            Log.w(TAG, "StorDBonEvent mTvStoreManager null, service-->mCurrentInputId:" + mCurrentInputId + ", mSourceType:"+mSourceType + ", mChildClassName =" + mChildClassName);
        }
    }

    public void resetScanStoreListener() {
        mTvControlManager.setStorDBListener(this);
        Log.d(TAG, "resetScanStoreListener service-->mCurrentInputId:" + mCurrentInputId + ", mSourceType:"+mSourceType + ", mChildClassName =" + mChildClassName);
    }

    @Override
    public void onFrameStable(TvControlManager.ScanningFrameStableEvent event) {
        Log.d(TAG, "scanning frame stable!");
        Bundle bundle = new Bundle();
        bundle.putInt(DroidLogicTvUtils.SIG_INFO_C_FREQ, event.CurScanningFrq);
        if (mSession != null)
            mSession.notifySessionEvent(DroidLogicTvUtils.SIG_INFO_C_SCANNING_FRAME_STABLE_EVENT, bundle);
    }

    public void onUpdateCurrentChannel(ChannelInfo channel, boolean store) {}

    public final class SomeArgs {
        public Object arg1;
        public Object arg2;

        public SomeArgs() {

        }

        public void clear() {
            arg1 = null;
            arg2 = null;
        }
    }

    protected  boolean setSurfaceInService(Surface surface, TvInputBaseSession session ) {
        Log.d(TAG, "setSurfaceInService, surface: " + surface + " session: " + session);
        /*
        Message message = mSessionHandler.obtainMessage();
        message.what = MSG_DO_SET_SURFACE;
        synchronized(this) {
            SomeArgs args = new SomeArgs();
            args.arg1 = surface;
            args.arg2 = session;

            message.obj = args;
        }
        mSessionHandler.sendMessageAtFrontOfQueue(message);
        */
        PowerManager.WakeLock setSurfaceWakeLock = null;
        PowerManager pm = getSystemService(PowerManager.class);
        setSurfaceWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "InSetSurfaceNull");
        setSurfaceWakeLock.setReferenceCounted(false);

        try {
            if (surface == null) {
                Log.d(TAG, "acquireWakeLock " + setSurfaceWakeLock);
                setSurfaceWakeLock.acquire(4_500);
            }

            doSetSurface(surface, session);

        } finally {
            if (setSurfaceWakeLock.isHeld()) {
                Log.d(TAG, "releaseWakeLock " + setSurfaceWakeLock);
                setSurfaceWakeLock.release();
            }
        }

        if (surface == null && session != null) {
            session.hideUI();
        } else if (surface != null) {
            setAudioDelay(true);
        }
        return false;
    }


    protected  boolean doTuneInService(Uri channelUri, int sessionId) {
        Log.d(TAG, "doTuneInService onTune channelUri=" + channelUri);

        Message message = mSessionHandler.obtainMessage(MSG_DO_TUNE, sessionId, 0, channelUri);
        mSessionHandler.sendMessageAtFrontOfQueue(message);
        if (mSession != null)
            mSession.hideUI();

        return false;
    }

    private final class SurfaceHandler extends Handler {
        @Override
        public void handleMessage(Message message) {
        if (DEBUG)
            Log.d(TAG, "handleMessage, msg.what=" + message.what);
        switch (message.what) {
            case MSG_DO_TUNE:
                mSessionHandler.removeMessages(MSG_DO_TUNE);
                doTune((Uri)message.obj, message.arg1);
                break;
            case MSG_DO_SET_SURFACE:
                SomeArgs args = (SomeArgs) message.obj;
                doSetSurface((Surface)args.arg1, (TvInputBaseSession)args.arg2);
                break;
            case MSG_HIDE_QMS_FPS_TEXT:
                if (mSession != null && mSession.mOverlayView != null) {
                    mSession.mOverlayView.setQmsFpsTextVisibility(false);
                }
            }
        }
    }

    private boolean createDecoder() {
        String str = "OMX.amlogic.avc.decoder.awesome.secure";
        try {
            mMediaCodec1 = MediaCodec.createByCodecName(str);
            } catch (Exception exception) {
            Log.d(TAG, "Exception during decoder1 creation", exception);
            decoderRelease();
            return false;
        }
        try {
            mMediaCodec2 = MediaCodec.createByCodecName(str);
            } catch (Exception exception) {
            Log.d(TAG, "Exception during decoder2 creation", exception);
            decoderRelease();
            return false;
        }
        try {
            mMediaCodec3 = MediaCodec.createByCodecName(str);
            } catch (Exception exception) {
            Log.d(TAG, "Exception during decoder3 creation", exception);
            decoderRelease();
            return false;
        }

        Log.d(TAG, "createDecoder done");
        return true;
    }

    private void decoderRelease() {
        if (mMediaCodec1 != null) {
            try {
                mMediaCodec1.stop();
                } catch (IllegalStateException exception) {
                mMediaCodec1.reset();
                // IllegalStateException happens when decoder fail to start.
                Log.d(TAG, "IllegalStateException during decoder1 stop", exception);
                } finally {
                    try {
                        mMediaCodec1.release();
                    } catch (IllegalStateException exception) {
                        Log.d(TAG, "IllegalStateException during decoder1 release", exception);
                    }
                    mMediaCodec1 = null;
            }
        }

        if (mMediaCodec2 != null) {
            try {
                mMediaCodec2.stop();
                } catch (IllegalStateException exception) {
                mMediaCodec2.reset();
                // IllegalStateException happens when decoder fail to start.
                Log.d(TAG, "IllegalStateException during decoder2 stop", exception);
                } finally {
                    try {
                        mMediaCodec2.release();
                    } catch (IllegalStateException exception) {
                        Log.d(TAG, "IllegalStateException during decoder2 release", exception);
                    }
                    mMediaCodec2 = null;
            }
        }

        if (mMediaCodec3 != null) {
            try {
                mMediaCodec3.stop();
                } catch (IllegalStateException exception) {
                mMediaCodec3.reset();
                // IllegalStateException happens when decoder fail to start.
                Log.d(TAG, "IllegalStateException during decoder3 stop", exception);
                } finally {
                    try {
                        mMediaCodec3.release();
                    } catch (IllegalStateException exception) {
                        Log.d(TAG, "IllegalStateException during decoder3 release", exception);
                    }
                    mMediaCodec3 = null;
            }
        }

        Log.d(TAG, "decoderRelease done");
    }

    private void doSetSurface(Surface surface, TvInputBaseSession session) {
        Log.d(TAG, "doSetSurface inputId=" + mCurrentInputId + " number=" + session.mId + " surface=" + surface);

        if (surface == null) {
            Log.d(TAG, "doSetSurface surface is null SwitchSourceTime = " + getUptimeSeconds());

            Log.d(TAG, "mHardware=" + mHardware + " mConfigs=" + Arrays.toString(mConfigs) + " mSession=" + mSession);
            if (mHardware != null && mConfigs != null
                    && mSession != null && session.mId == mSession.mId) {
                Log.d(TAG, "exited TV source, so stop TV play");
                mSurface = null;
                stopTvPlay(session.mId, true);
                setAudioDelay(false);
                releaseHardware();
            }
            Log.d(TAG, "surface is null finish, return SwitchSourceTime = " + getUptimeSeconds());
            return;
        }
        Log.d(TAG, "doSetSurface surface is not null SwitchSourceTime = " + getUptimeSeconds());
        if (surface != null && !surface.isValid()) {
            Log.d(TAG, "onSetSurface get invalid surface");
            return;
        } else if (surface != null) {
            if (isTunerFramework && !mFirstSetSurface && surface != mSurface) {
                Log.d(TAG, "release dtv device");
                DtvKitController.getInstance(this).releaseDtvDevice();
            }
            mFirstSetSurface = false;
            if (mSurface != null && surface != null && mSurface != surface && mSession != null) {
                boolean needStopTv = !TextUtils.equals(session.getInputId(), mSession.getInputId());
                Log.d(TAG, "TvView swithed,  needStopTv=" + needStopTv);
                stopTvPlay(mSession.mId, needStopTv);
            }
            registerInputSession(session);
            setCurrentSessionById(session.mId);
            mSurface = surface;
        }
        synchronized (mHardwareLock) {
            acquireHardware(mTvInputManager.getTvInputInfo(mCurrentInputId));
            if (mHardware != null && mSurface != null && mConfigs != null && mConfigs.length > 0 && mSurface.isValid()) {
                //createDecoder();
                //decoderRelease();
                if (mDeviceId == DroidLogicTvUtils.DEVICE_ID_AV1 || mDeviceId == DroidLogicTvUtils.DEVICE_ID_AV2) {
                    mAudioManager.setParameters("hal_param_Audio_Patch=LINEIN " + (mIsPip ? "OFF" : "ON"));
                } else if (mDeviceId >= DroidLogicTvUtils.DEVICE_ID_HDMI1 || mDeviceId == DroidLogicTvUtils.DEVICE_ID_HDMI4){
                    mAudioManager.setParameters("hal_param_Audio_Patch=HDMIIN " + (mIsPip ? "OFF" : "ON"));
                }
                if (isPlayingATVInDTVMode || mIsPip || isATVSource()) {
                    if (mConfigs.length >= 2) {
                        mHardware.setSurface(mSurface,mConfigs[1]);
                    } else {
                        Log.e(TAG, "mConfigs only one");
                    }
                } else {
                    mHardware.setSurface(mSurface, mConfigs[0]);
                }
                //completeTvViewFastSwitch();
            }
        }

        if (mPendingTune.hasPendingEventToProcess(session.mId) && mConfigs != null && mHardware != null) {
            doTune(mPendingTune.mUri, mPendingTune.mSessionId);
            mPendingTune.reset();
        }
    }

    public int doTune(Uri uri, int sessionId) {
        Log.d(TAG, "doTune, uri = " + uri + "SwitchSourceTime = " + getUptimeSeconds());
        if (mConfigs == null || mHardware == null) {
            doTuneFinish(ACTION_FAILED, uri, sessionId);
            mPendingTune.setPendingEvent(uri, sessionId);
            return ACTION_FAILED;
        }
        int result = startTvPlay();
        Log.d(TAG, "startTvPlay,result= " + result);
        if (mConfigs.length == 0 || result != ACTION_SUCCESS) {
            doTuneFinish(ACTION_FAILED, uri, sessionId);
            if (1 == mSystemControlManager.getScreenColorForSignalChange()) {
                mTvControlManager.request("setTestPattern","{\"blue\":1}");//tune tv source fail , need set test pattern
            }
            if (result == ACTION_PENDING)
                mPendingTune.setPendingEvent(uri, sessionId);
            else if (result == ACTION_FAILED && mSession != null)
                mSession.notifyVideoUnavailable(TvInputManager.VIDEO_UNAVAILABLE_REASON_UNKNOWN);
            return ACTION_FAILED;
        }
        if (checkHDMISwitchBoardStatus(0) && isHdmiDeviceId(mDeviceId)) {
            int portIndex = mDeviceId - DroidLogicTvUtils.DEVICE_ID_HDMI1 + 1;
            boolean portConnected = false;
            try {
                portConnected = HdmiInputSwitchClient.getInstance().getPortStatus(portIndex);
            } catch (RemoteException | RuntimeException e) {
                Log.d(TAG, "getPortStatus failed for port " + portIndex
                    + ", reason=" + e.getClass().getSimpleName() + ": " + e.getMessage());
                portConnected = false;
            }
            Log.d(TAG, "doTune, portConnected= " + portConnected);
            if (!portConnected) {
                mSession.notifyVideoUnavailable(TvInputManager.VIDEO_UNAVAILABLE_REASON_UNKNOWN);
                doTuneFinish(ACTION_FAILED, uri, sessionId);
                return ACTION_FAILED;
            }
        }
        if (mSystemControlManager != null) {
            mSystemControlManager.writeSysFs("/sys/class/deinterlace/di0/config", "hold_video 0");
            //ATV,HDMI,AV don't need tsync,or it will cause static frame.
            //online video and DTV will enable it automatically
            mSystemControlManager.writeSysFs("/sys/class/tsync/enable", "0");
        }

        doTuneFinish(ACTION_SUCCESS, uri, sessionId);
        return ACTION_SUCCESS;
    }

    private int startTvPlay() {
        Log.d(TAG, "startTvPlay mHardware=" + mHardware + " mConfigs.length=" + mConfigs.length);
        if (mHardware != null && mConfigs != null && mConfigs.length > 0) {
            if (mSurface == null) {
                return ACTION_PENDING;
            } else {
                return ACTION_SUCCESS;
            }
        }
        return ACTION_FAILED;
    }

    public int stopTvPlay(int sessionId, boolean needStopTv) {
        Log.d(TAG, "stopTvPlay:"+sessionId+" mHardware:"+mHardware);
        if (mHardware != null && mConfigs.length > 0) {
            Log.d(TAG, "needStopTv=" + needStopTv);
            if (!needStopTv) {
                Log.d(TAG, "enableTvViewFastSwitch");
//                enableTvViewFastSwitch();
            }
            PowerManager.WakeLock audioPatchWakeLock = null;
            if (isHdmiDeviceId(mDeviceId)) {
                PowerManager pm = getSystemService(PowerManager.class);
                audioPatchWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "setSurfaceNull");
                if (audioPatchWakeLock != null) {
                    Log.d(TAG, "acquireWakeLock " + audioPatchWakeLock);
                    audioPatchWakeLock.acquire();
                }
            }
            mHardware.setSurface(null, null);
            if (isHdmiDeviceId(mDeviceId)) {
                if (audioPatchWakeLock != null) {
                    Log.d(TAG, "releaseWakeLock " + audioPatchWakeLock);
                    if (audioPatchWakeLock.isHeld()) {
                        audioPatchWakeLock.release();
                    }
                }
            }
            tvPlayStopped(sessionId);
        }
        if (mSessionHandler != null) {
            mSessionHandler.removeCallbacksAndMessages(null);
        }

        mTvControlManager.request("setTestPattern","{\"blue\":0}");//exit tv source, need test pattern is black
        if (mCurrentInputId != null && TextUtils.equals(mCurrentInputId, getCurrentInput(mContext))) {
            exitInput(mContext);
        }
        return ACTION_SUCCESS;
    }
    public void setCurrentSessionById(int sessionId){}
    public void doTuneFinish(int result, Uri uri, int sessionId){};
    public void tvPlayStopped(int sessionId){};

    protected int getCurrentSessionId() {
        return mCurrentSessionId;
    }

    @Override
    public TvInputInfo onHardwareAdded(TvInputHardwareInfo hardwareInfo) {
        if (hardwareInfo.getDeviceId() != getDeviceSourceType() || hasInfoExisted(hardwareInfo))
            return null;

        TvInputInfo info = null;
        ResolveInfo rInfo = getResolveInfo(getDeviceClassName());
        TvInputInfo.Builder build = new TvInputInfo.Builder(getApplicationContext(),
                new ComponentName(DroidLogicTvUtils.TV_DROIDLOGIC_PACKAGE, getDeviceClassName()))
                .setTvInputHardwareInfo(hardwareInfo)
                .setLabel(getTvInputInfoLabel(hardwareInfo.getDeviceId()));
        if (hardwareInfo.getDeviceId() == DroidLogicTvUtils.DEVICE_ID_AV1 || hardwareInfo.getDeviceId() == DroidLogicTvUtils.DEVICE_ID_AV2) {
            build.setIcon(getIconFromResource(this, R.drawable.settings_input_component));
        }
        info = build.build();

        updateInfoListIfNeededLocked(hardwareInfo, info, false);
        //acquireHardware(info);
        SystemParameterConfigurator.getInstance(getApplicationContext()).readAndApplyAllConfigs(info);
        return info;
    }

    @Override
    public String onHardwareRemoved(TvInputHardwareInfo hardwareInfo) {
        if (hardwareInfo.getType() != getDeviceSourceType())
            return null;

        TvInputInfo info = getTvInputInfo(hardwareInfo);
        String id = null;
        if (info != null)
            id = info.getId();

        updateInfoListIfNeededLocked(hardwareInfo, info, true);
        //releaseHardware();
        return id;
    }

    /**
    * This callback is called when HdmiControlService update the cec device info,
    * So most of the times it's not triggered by a hotplug action, which means
    * New device is added here. As a result, we should not do the useless work
    * of onHdmiDeviceRemoved and onHdmiDeviceAdded when it's the same device.
    */
    @Override
    public TvInputInfo onHdmiDeviceAdded(HdmiDeviceInfo deviceInfo) {
        if (deviceInfo == null) {
            Log.e(TAG, "onHdmiDeviceAdded device null");
            return null;
        }
        int phyaddr = deviceInfo.getPhysicalAddress();
        int hdmiDeviceId = deviceInfo.getId();
        int keyDeviceId = hdmiDeviceId + DroidLogicTvUtils.DEVICE_ID_OFFSET;
        int sourceType = deviceInfo.getPortId() + DroidLogicTvUtils.DEVICE_ID_HDMI1 - 1;
        if (sourceType < DroidLogicTvUtils.DEVICE_ID_HDMI1
                || sourceType > DroidLogicTvUtils.DEVICE_ID_HDMI4
                || sourceType != mSourceType) {
            return null;
        }

        if (getTvInputInfo(keyDeviceId) != null) {
            Log.d(TAG, "onHdmiDeviceAdded, phyaddr:" + phyaddr + " already add");
            return getTvInputInfo(keyDeviceId);
        }

        Log.d(TAG, "onHdmiDeviceAdded " + deviceInfo);

        String parentId = null;
        TvInputInfo info = null;
        TvInputInfo parent = getTvInputInfo(sourceType);
        if (parent != null) {
            parentId = parent.getId();
        } else {
            Log.d(TAG, "onHdmiDeviceAdded, can't found parent");
            return null;
        }
        ResolveInfo service = getResolveInfo(getDeviceClassName());
        if (service != null) {
            info = new TvInputInfo.Builder(getApplicationContext(),
                    new ComponentName(DroidLogicTvUtils.TV_DROIDLOGIC_PACKAGE, getDeviceClassName()))
                    .setHdmiDeviceInfo(deviceInfo)
                    .setParentId(parentId)
                    .setLabel(deviceInfo.getDisplayName())
                    .build();
        }
        updateInfoListIfNeededLocked(keyDeviceId, info, false);
        // We should not do this work here, the previous logic has to add lots of if-else to
        // process mounts of issues it causes. There are mainly two cases to be considered:
        // 1.User's action. User Tv's remote to do the source switch, or use playback's remote
        // to do the otp. 2.Playback hotplug in, or swith the hdmi_cec_enabled settings. We
        // need to make sure tv could tune to the channel that has been set before.
        //mHdmiCecManager.selectHdmiDevice(deviceInfo.getLogicalAddress());
        return info;
    }

    @Override
    public String onHdmiDeviceRemoved(HdmiDeviceInfo deviceInfo) {
        if (deviceInfo == null) {
            Log.e(TAG, "onHdmiDeviceRemoved device null");
            return null;
        }
        Log.d(TAG, "onHdmiDeviceRemoved " + deviceInfo);
        int phyaddr = deviceInfo.getPhysicalAddress();
        int hdmiDeviceId = deviceInfo.getId();
        int keyDeviceId = hdmiDeviceId + DroidLogicTvUtils.DEVICE_ID_OFFSET;
        int sourceType = deviceInfo.getPortId() + DroidLogicTvUtils.DEVICE_ID_HDMI1 - 1;
        if (sourceType < DroidLogicTvUtils.DEVICE_ID_HDMI1
                || sourceType > DroidLogicTvUtils.DEVICE_ID_HDMI4
                || sourceType != mSourceType) {
            return null;
        }
        TvInputInfo info = getTvInputInfo(keyDeviceId);
        if (info == null) {
            Log.e(TAG, "onHdmiDeviceRemoved tv input info null");
            return null;
        }
        updateInfoListIfNeededLocked(keyDeviceId, info, true);
        return info.getId();
    }

    @Override
    public void onHdmiDeviceUpdated(HdmiDeviceInfo deviceInfo) {
        if (deviceInfo == null) {
            Log.e(TAG, "onHdmiDeviceUpdated device null");
            return;
        }
        int phyaddr = deviceInfo.getPhysicalAddress();
        int hdmiDeviceId = deviceInfo.getId();
        int keyDeviceId = hdmiDeviceId + DroidLogicTvUtils.DEVICE_ID_OFFSET;
        int sourceType = deviceInfo.getPortId() + DroidLogicTvUtils.DEVICE_ID_HDMI1 - 1;
        if (sourceType < DroidLogicTvUtils.DEVICE_ID_HDMI1
                || sourceType > DroidLogicTvUtils.DEVICE_ID_HDMI4
                || sourceType != mSourceType) {
            return;
        }
        Log.d(TAG, "onHdmiDeviceUpdated " + deviceInfo);
        TvInputInfo info = getTvInputInfo(keyDeviceId);
        if (info == null) {
            Log.e(TAG, "onHdmiDeviceUpdated tv input info null");
            return;
        }
        TvInputInfo updatedInfo = new TvInputInfo.Builder(
            getApplicationContext(),
            new ComponentName(DroidLogicTvUtils.TV_DROIDLOGIC_PACKAGE, getDeviceClassName()))
            .setHdmiDeviceInfo(deviceInfo)
            .setParentId(info.getParentId())
            .setLabel(deviceInfo.getDisplayName())
            .build();
        mTvInputManager.updateTvInputInfo(updatedInfo);
    }

    private void initTvStoreManager() {
        if (mTvStoreManager == null) {
            int channel_number_start = 1;
            if (mSystemControlManager != null)
                channel_number_start = mSystemControlManager.getPropertyInt("tv.channel.number.start", 1);
            mTvStoreManager = new TvStoreManager(this, mCurrentInputId, channel_number_start) {
            @Override
            public void onEvent(String eventType, Bundle eventArgs) {
                Log.d(TAG, "TvStoreManager.onEvent:"+eventType);
                if (mSession != null)
                    mSession.notifySessionEvent(eventType, eventArgs);
                else
                    Log.d(TAG, "mSession is null, no need to notify tvview.callback");
            }
            @Override
            public void onUpdateCurrent(ChannelInfo channel, boolean store) {
                onUpdateCurrentChannel(channel, store);
            }
            @Override
            public void onDtvNumberMode(String mode) {
                DataProviderManager.putStringValue(DroidLogicTvInputService.this, DroidLogicTvUtils.TV_KEY_DTV_NUMBER_MODE, "lcn");
            }
            public void onScanEnd() {
                mTvControlManager.DtvStopScan();
            }
        };
    }}

    private float getUptimeSeconds() {
       return  (float)SystemClock.uptimeMillis() / 1000;
    }

    public void notifyAppEasStatus(boolean isStarted){
        Log.d(TAG, "notifyAppEasStatus:"+isStarted);
        Bundle bundle = new Bundle();
        bundle.putInt(DroidLogicTvUtils.SIG_INFO_EAS_STATUS, isStarted ? 1 : 0);
        if (mSession != null) {
            mSession.notifySessionEvent(DroidLogicTvUtils.SIG_INFO_EAS_EVENT, bundle);
        }
    }

    private class PendingTuneEvent {
        private int mSessionId;
        private Uri mUri;
        private boolean hasPendingTune = false;

        public void PendingTuneEvent() {}
        public void setPendingEvent(Uri uri, int id) {
            if (DEBUG)
                Log.d(TAG, "PendingTune, uri=" + uri+ ",id:"+id);
            mSessionId = id;
            mUri = uri;
            hasPendingTune = true;
        }

        public boolean hasPendingEventToProcess(int id) {
            if (DEBUG)
                Log.d(TAG, "hasPendingEventToProcess, id=" + id+ ",mSessionId:"+mSessionId);
            return hasPendingTune && (mSessionId == id);
        }

        public void reset() {
            mUri = null;
            mSessionId = -1;
            hasPendingTune = false;
       }
    }

    public int getCaptionRawUserStyle() {
        return Secure.getInt(
                mContentResolver, ACCESSIBILITY_CAPTIONING_PRESET, 0);
    }

    private static final String INPUT_ID_ADTV = "com.droidlogic.tvinput/.services.ADTVInputService/HW16";
    private void initTvPlaySetting() {
        if (!TextUtils.isEmpty(getCurrentInput(getApplicationContext())) && isDeviceBooting()) {
            exitInput(getApplicationContext());
        }
        //tv_current_device_id
        if (DataProviderManager.getIntValue(this, DroidLogicTvUtils.TV_CURRENT_DEVICE_ID, -1) == -1) {
            DataProviderManager.putIntValue(this, DroidLogicTvUtils.TV_CURRENT_DEVICE_ID,
                      DroidLogicTvUtils.DEVICE_ID_ADTV);
        }

        //tv_current_inputid
        if (TextUtils.isEmpty(DroidLogicTvUtils.getCurrentInputId(this))) {
            DroidLogicTvUtils.setCurrentInputId(this, INPUT_ID_ADTV);
        }

        //tv_search_inputid
        if (TextUtils.isEmpty(DroidLogicTvUtils.getSearchInputId(this))) {
            DataProviderManager.putStringValue(this, DroidLogicTvUtils.TV_SEARCH_INPUTID, INPUT_ID_ADTV);
        }

        //tv_search_type
        if (TextUtils.isEmpty(DataProviderManager.getStringValue(this, DroidLogicTvUtils.TV_SEARCH_TYPE, null))) {
            String country = mTvControlManager.getTvDefaultCountry();
            if (!TextUtils.isEmpty(country)) {
                Log.i(TAG, "initTvPlaySetting first boot, init search type, curCountry:" + country);
                if (mTvControlManager.GetTvAtvSupport(country) && !country.equals("MX") && !country.equals("US")) {
                    DataProviderManager.putStringValue(this, DroidLogicTvUtils.TV_SEARCH_TYPE, "ATV");
                } else if (mTvControlManager.GetTvDtvSupport(country)) {
                    DataProviderManager.putStringValue(this, DroidLogicTvUtils.TV_SEARCH_TYPE,
                            TvScanConfig.GetTvDtvSystemList(country).get(0));
                } else {
                    Log.w(TAG, "initTvPlaySetting not support atv and dtv, country:" + country);
                }
            }
        }

        DataProviderManager.putStringValue(this, DroidLogicTvUtils.TV_SESSION_STATE, "free");
        DataProviderManager.putIntValue(this, DroidLogicTvUtils.TV_SESSION_COUNT, 0);
    }

    // refresh audio delay param when select source or deselect source
    private void setAudioDelay(boolean isTvSource) {
        String searchType = DroidLogicTvUtils.getSearchType(mContext);
        int audioSource = 0;
        if (!isTvSource) {
            audioSource = DroidAudioManager.AUDIO_OUTPUT_DELAY_SOURCE_MEDIA;
        } else {
            if (DroidLogicTvUtils.DEVICE_ID_ADTV == mSourceType) {
                if (searchType.equals("ATV")) {
                    audioSource = DroidAudioManager.AUDIO_OUTPUT_DELAY_SOURCE_ATV;
                } else {
                    audioSource = DroidAudioManager.AUDIO_OUTPUT_DELAY_SOURCE_DTV;
                }
            } else if (DroidLogicTvUtils.DEVICE_ID_AV1 == mSourceType || DroidLogicTvUtils.DEVICE_ID_AV2 == mSourceType) {
                audioSource = DroidAudioManager.AUDIO_OUTPUT_DELAY_SOURCE_AV;
            } else if (mSourceType >= DroidLogicTvUtils.DEVICE_ID_HDMI1 && mSourceType <= DroidLogicTvUtils.DEVICE_ID_HDMI4) {
                audioSource = DroidAudioManager.AUDIO_OUTPUT_DELAY_SOURCE_HDMI;
            } else {
                audioSource = DroidAudioManager.AUDIO_OUTPUT_DELAY_SOURCE_MEDIA;
            }
        }
        mDroidAudioManager.setTvSourceType(audioSource);
    }

    private boolean isHdmiDeviceId(int deviceId) {
        return deviceId >= DroidLogicTvUtils.DEVICE_ID_HDMI1 &&
               deviceId <= DroidLogicTvUtils.DEVICE_ID_HDMI4;

    }

    private boolean isATVSource() {
        return mDeviceId == DroidLogicTvUtils.DEVICE_ID_ADTV && DroidLogicTvUtils.isATV(mContext);
    }

    private Icon getIconFromResource(Context context, int resourceId) {
        Bitmap bitmap = BitmapFactory.decodeResource(context.getResources(), resourceId);
        return Icon.createWithBitmap(bitmap);
    }

    private static String getCurrentInput(Context context) {
        if (context == null) {
            return NON_EXTERNAL_INPUT;
        }
        String savedInputId = Settings.Secure.getString(
                context.getContentResolver(), TV_LAST_USED_INPUT_ID);
        return savedInputId == null ? NON_EXTERNAL_INPUT : savedInputId;
    }

    private void exitInput(Context context) {
        if (context == null) {
            return;
        }
        Log.i(TAG, "exitInput, set current input to null");
        Settings.Secure.putString(context.getContentResolver(), TV_LAST_USED_INPUT_ID, NON_EXTERNAL_INPUT);
    }

    private boolean isDeviceBooting() {
        String bootCompleted = android.os.SystemProperties.get("sys.boot_completed", "0");
        Log.i(TAG, "isDeviceBooting, bootCompleted : " + bootCompleted);
        return "0".equals(bootCompleted);
    }
}

/*
 * Copyright (c) 2014 Amlogic, Inc. All rights reserved.
 *
 * This source code is subject to the terms and conditions defined in the
 * file 'LICENSE' which is part of this source code package.
 *
 * Description: JAVA file
 */

package com.droidlogic.tvinput.services;

import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.content.Intent;
import android.hardware.hdmi.HdmiControlManager;
import android.hardware.hdmi.HdmiTvClient;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.hardware.hdmi.HdmiTvClient.SelectCallback;
import android.media.AudioManager;
import android.media.tv.TvContentRating;
import android.media.tv.TvInputManager;
import android.media.tv.TvInputService;
import android.media.tv.TvInputInfo;
import android.media.tv.TvTrackInfo;
import android.media.tv.TvStreamConfig;
import android.media.tv.TvInputManager.Hardware;
import android.provider.Settings;
import android.provider.Settings.Global;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Message;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.os.Build;
import android.text.TextUtils;
import android.util.Log;
import android.view.KeyEvent;
import android.view.Surface;
import android.view.View;
import android.view.LayoutInflater;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.droidlogic.app.DroidAudioManager;
import com.droidlogic.app.DataProviderManager;
import com.droidlogic.app.SystemControlManager;
import com.droidlogic.app.SystemControlEvent;
import com.droidlogic.app.DroidPqManager;
import com.droidlogic.app.tv.DroidLogicHdmiCecManager;
import com.droidlogic.app.tv.DroidLogicTvUtils;
import com.droidlogic.app.tv.TvControlManager;

import androidx.annotation.NonNull;

import com.droidlogic.tvinput.Utils;
import com.droidlogic.tvinput.widget.DroidLogicOverlayView;

public abstract class TvInputBaseSession extends TvInputService.Session implements Handler.Callback,
    SystemControlEvent.HdrInfoListener, TvControlManager.TvserverRestartListener, DroidPqManager.HdrInfoListener {
    private static final boolean DEBUG = true;
    protected final String TAG = getClass().getSimpleName();

    private static final String EXTRA_KEY_VIDEO_HDR_INFO_INDICATION = "video_hdr_info_indication";
    private static final String EXTRA_KEY_SURROUND_SOUND_INFO_INDICATION = "surround_sound_info_indication";
    private static final String ACTION_AUDIO_FORMAT_CHANGE = "droidlogic.audioservice.action.AUDIO_FORMAT";
    private static final String AUDIO_FORMAT_KEY = "audio_format";
    private static final String AUDIO_FORMAT_VALUE_VALUE = "audio_format_value";
    private static final String FLAG_AUDIO_FORMAT_DOLBY = "Dolby Audio";

    private static final int SESSION_CTEATED = 0;
    private static final int SESSION_RELEASED = 1;

    private static final int    MSG_REGISTER_BROADCAST = 8;
    private static final int    MSG_DO_PRI_CMD              = 9;
    protected static final int  MSG_SUBTITLE_SHOW           = 10;
    protected static final int  MSG_SUBTITLE_HIDE           = 11;
    protected static final int  MSG_DO_RELEASE              = 12;
    protected static final int  MSG_AUDIO_MUTE              = 13;
    protected static final int  MSG_IMAGETEXT_SET           = 14;
    protected static final int  MSG_IMAGETEXT_RESET         = 15;

    ////add for get hdmi info
    protected static final int MSG_UPDATE_HDMI_HDR = 30;
    protected static final int MSG_UPDATE_HDMI_AUDIO_FORMAT = 31;
    protected static final int MSG_CLEAR_INFO = 32;
    protected static final int MSG_DELAY_PERIOD = 2000;//2s

    //msg to show dolby vision icon
    protected static final int MSG_SHOW_DOLBY_VSION = 40;
    protected static final int CHECK_DOLBY_VISION_MAX_COUNT = 5;
    protected static final int MSG_DISPLAY_PERIOD = 3000;

    protected static final int TVINPUT_BASE_DELAY_SEND_MSG  = 10; // Filter message within 10ms, only the last message is processed
    protected static final int TVINPUT_SET_AUDIO_MUTE_DELAY  = 500;
    private Context mContext;
    public int mId;
    private String mInputId;
    private TvInputInfo mTvInputInfo;
    private int mDeviceId;
    private DroidAudioManager mDroidAudioManager;
    private TvInputManager mTvInputManager;
    private boolean mHasRetuned = false;
    protected Handler mSessionHandler;
    private SystemControlManager mSystemControlManager = null;
    private SystemControlEvent mSystemControlEvent;
    private TvControlManager mTvControlManager;
    protected DroidLogicOverlayView mOverlayView = null;
    private DroidPqManager mDroidPqManager = null;

    protected boolean isBlockNoRatingEnable = false;
    protected boolean isUnlockCurrent_NR = false;
    DroidLogicHdmiCecManager mDroidLogicHdmiCecManager = null;
    public boolean isSurfaceAlive = true;

    private boolean isHdmiDevice = false;
    private String mHdmiHdrInfo = null;
    private String mHdmiAudioFormatInfo = null;
    private AudioManager mAudioManager;
    //msg to dolby vision flag
    private int mCheckDolbyVisonCount = 0;
    TvTrackInfo mPassthroughVideoTrack = null;
    TvTrackInfo mPassthroughAudioTrack = null;
    int mVideoWidth = 0;
    int mVideoHeight = 0;
    int mVideoFrameRate = 0;
    private int mOverlayViewWidth = 0;
    private Hardware mHardware;

    private PlayerState mPlayerState = PlayerState.STOPPED;

    private enum PlayerState {
        STOPPED, PLAYING, BLOCKED, BAD_SIGNAL, AUDIO_ONLY, NOT_SUPPORT,
    }

    public TvInputBaseSession(Context context, String inputId, int deviceId) {
        super(context);
        mContext = context;
        mInputId = inputId;
        mDeviceId = deviceId;

        Log.d(TAG, "TvInputBaseSession, inputId " + inputId + " deviceId " + deviceId);
        mSystemControlManager = SystemControlManager.getInstance();
        mSystemControlEvent = SystemControlEvent.getInstance(null);
        mSystemControlManager.setListener(mSystemControlEvent);
        mDroidPqManager = DroidPqManager.getInstance(mContext);
        if (Build.VERSION.SDK_INT > 34) {
            mDroidPqManager.setHdrInfoListener(this);
        } else {
            mSystemControlEvent.setHdrInfoListener(this);
        }
        setSessionStateMachine(SESSION_CTEATED);

        mDroidAudioManager = DroidAudioManager.getInstance(mContext);
        mAudioManager = (AudioManager) mContext.getSystemService(Context.AUDIO_SERVICE);
        mTvControlManager = TvControlManager.getInstance();
        mTvControlManager.setTvserverRestartListener(this);
        mSessionHandler = new Handler(context.getMainLooper(), this);
        mTvInputManager = (TvInputManager)mContext.getSystemService(Context.TV_INPUT_SERVICE);
        mDroidLogicHdmiCecManager = DroidLogicHdmiCecManager.getInstance(mContext);
        isHdmiDevice = (DroidLogicTvUtils.parseTvSourceTypeFromDeviceId(deviceId) == TvControlManager.SourceInput_Type.SOURCE_TYPE_HDMI);
        sendSessionMessage(MSG_REGISTER_BROADCAST);

        if (mTvInputManager != null) {
            mTvInputInfo = mTvInputManager.getTvInputInfo(mInputId);
        }
    }

    public void setSessionId(int id) {
        mId = id;
    }

    public int getSessionId() {
        return mId;
    }

    public String getInputId() {
        return mInputId;
    }

    public int getDeviceId() {
        return mDeviceId;
    }

    public void setHardware(Hardware hardware) {
        mHardware = hardware;
    }

    public void sendSessionMessage(int cmd) {
        if (mSessionHandler == null)
            return;
        Message msg = mSessionHandler.obtainMessage(cmd);
        mSessionHandler.removeMessages(msg.what);
        msg.sendToTarget();
    }
    public void doRelease() {
        Log.d(TAG, "doRelease,input: " + mInputId + " " + this);
        mPlayerState = PlayerState.STOPPED;
        mContext.unregisterReceiver(mBroadcastReceiver);
        if (Build.VERSION.SDK_INT > 34) {
            mDroidPqManager.setHdrInfoListener(null);
        } else {
            mSystemControlEvent.setHdrInfoListener(null);
        }
        mSessionHandler.removeCallbacksAndMessages(null);
//        mSessionHandler = null;

        if (setSessionStateMachine(SESSION_RELEASED) == 0) {
            ((DroidLogicTvInputService)mContext).stopTvPlay(mId, true);
        }
    }

    private int setSessionStateMachine (int action) {
        int count = DataProviderManager.getIntValue(mContext, DroidLogicTvUtils.TV_SESSION_COUNT, 0);
        switch (action) {
                case SESSION_CTEATED:
                    count++;
                    break;
                case SESSION_RELEASED:
                    count--;
                    break;
        }

        if (count > 1) {
        } else if (count == 1) {
            if (mSystemControlManager.getPropertyBoolean(DroidLogicTvUtils.PROP_NEED_PREVIEW_WINDOW, false)) {
                int state = DataProviderManager.getIntValue(mContext, DroidLogicTvUtils.TV_SESSION_STATE, DroidLogicTvUtils.STATE_FREE);
                if (state == DroidLogicTvUtils.STATE_SWITCHING_HOME) {
                    DataProviderManager.putIntValue(mContext, DroidLogicTvUtils.TV_SESSION_STATE, DroidLogicTvUtils.STATE_PLAYING_HOME);
                } else if (state == DroidLogicTvUtils.STATE_SWITCHING_TVAPP) {
                    DataProviderManager.putIntValue(mContext, DroidLogicTvUtils.TV_SESSION_STATE, DroidLogicTvUtils.STATE_PLAYING_TVAPP);
                }
            }
        } else {
            DataProviderManager.putIntValue(mContext, DroidLogicTvUtils.TV_SESSION_STATE, DroidLogicTvUtils.STATE_FREE);
            count = 0;
        }
        DataProviderManager.putIntValue(mContext, DroidLogicTvUtils.TV_SESSION_COUNT, count);
        //Log.d(TAG, "setSessionStateMachine current state is :" + TvControlDataManager.getString(mContext.getContentResolver(), DroidLogicTvUtils.TV_SESSION_STATE) + "  count=" + count);

        return count;
    }

    public void doAppPrivateCmd(String action, Bundle bundle) {}
    public void doUnblockContent(TvContentRating rating) {}
    public boolean isRadioChannel() {
        return false;
    }

    @Override
    public void onSurfaceChanged(int format, int width, int height) {
        Log.d(TAG, "onSurfaceChanged: format="+format + " width=" + width + " height=" + height);
        if (width < 720 || height < 480) {
            mTvControlManager.SetPreviewWindowMode(true);
        } else {
            mTvControlManager.SetPreviewWindowMode(false);
        }
    }

    @Override
    public void onSetStreamVolume(float volume) {
        Log.d(TAG, "onSetStreamVolume volume = " + volume + ", " + mHardware);
        if (mHardware != null) {
            mHardware.setStreamVolume(volume);
        }
        Message msg = mSessionHandler.obtainMessage(MSG_AUDIO_MUTE);
        if (0.0f == volume || 1.0f == volume) {
            msg.arg1 = Math.round(volume);
            mSessionHandler.removeMessages(msg.what);
            mSessionHandler.sendMessageDelayed(msg, TVINPUT_BASE_DELAY_SEND_MSG);
        }
    }

    @Override
    public void onAppPrivateCommand(String action, Bundle data) {
        if (DEBUG)
            Log.d(TAG, "onAppPrivateCommand, action = " + action);

        if (mSessionHandler == null)
            return;
        Message msg = mSessionHandler.obtainMessage(MSG_DO_PRI_CMD);
        msg.setData(data);
        msg.obj = action;
        msg.sendToTarget();
    }

    @Override
    public void onSetCaptionEnabled(boolean enabled) {
        // TODO Auto-generated method stub
    }

    @Override
    public void onUnblockContent(TvContentRating unblockedRating) {
        if (DEBUG)
            Log.d(TAG, "onUnblockContent");

        doUnblockContent(unblockedRating);
    }

    public void initOverlayView(int resId) {
        LayoutInflater inflater = (LayoutInflater)
                mContext.getSystemService(Context.LAYOUT_INFLATER_SERVICE);
        mOverlayView = (DroidLogicOverlayView)inflater.inflate(resId, null);
        setOverlayViewEnabled(true);
    }

    private  BroadcastReceiver mBroadcastReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent.getAction().equals(Intent.ACTION_SCREEN_OFF)) {
                if (DEBUG) Log.d(TAG, "Received ACTION_SCREEN_OFF");
                setOverlayViewEnabled(false);
                onSetSurface(null);
            } else if (intent.getAction().equals(Intent.ACTION_SCREEN_ON)) {
                if (DEBUG) Log.d(TAG, "Received ACTION_SCREEN_ON");
                setOverlayViewEnabled(true);
            } else if (ACTION_AUDIO_FORMAT_CHANGE.equals(intent.getAction())) {
                final String audioFormat = intent.getStringExtra(AUDIO_FORMAT_KEY);
                int audioFormatValue = intent.getIntExtra(AUDIO_FORMAT_VALUE_VALUE,0);
                Log.d(TAG, "AUDIO_FORMAT is: "+ audioFormat + "AUDIO_FORMAT_KEY is : " + audioFormatValue);
                if (Utils.isGtvEnabled(mContext) && isHdmiDevice) {
                    notifyPassthroughAudioTrack(audioFormatValue, audioFormat);
                }
            }
        }
    };

    @Override
    public View onCreateOverlayView() {
        return mOverlayView;
    }

    @Override
    public void onOverlayViewSizeChanged(int width, int height) {
        Log.d(TAG, "onOverlayViewSizeChanged: "+width+","+height);
        if (width != mOverlayViewWidth && mOverlayViewWidth != 0) {
            mOverlayView.updateView(width, height);
        }
        mOverlayViewWidth = width;
    }

    @Override
    public void notifyVideoAvailable() {
        Log.d(TAG, "notifyVideoAvailable");
        super.notifyVideoAvailable();
        if (Utils.isGtvEnabled(mContext)
            && mDeviceId != DroidLogicTvUtils.DEVICE_ID_ADTV
            && mPlayerState != PlayerState.BLOCKED
            && mSessionHandler.hasMessages(MSG_AUDIO_MUTE)) {
            Message delayedMessage = mSessionHandler.obtainMessage(MSG_AUDIO_MUTE);
            delayedMessage.arg1 = 1;
            mSessionHandler.removeMessages(MSG_AUDIO_MUTE);
            mSessionHandler.sendMessage(delayedMessage);
        }
        mPlayerState = PlayerState.PLAYING;
        if (mOverlayView != null) {
            mOverlayView.setImageVisibility(isRadioChannel());
            mOverlayView.setTextVisibility(false);
        }

        if (Utils.isGtvEnabled(mContext) && isHdmiDevice) {
            int hdrType = 0;
            if (Build.VERSION.SDK_INT > Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                hdrType = mDroidPqManager.getSourceHdrType();
            } else {
                hdrType = mSystemControlManager.GetSourceHdrType();
            }
            mHdmiHdrInfo = getGtvHdmiHdrInfo(hdrType);
            Log.d(TAG, "notifyVideoAvailable hdrType " + hdrType);
            notifyPassthroughVideoTrack();
        }

        if (isHdmiDevice) {
            checkHdmiInfoOnVideoAvailable();
        }
    }

    @Override
    public void notifyVideoUnavailable(int reason) {
        if (reason == TvInputManager.VIDEO_UNAVAILABLE_REASON_UNKNOWN) {
            if (mPlayerState == PlayerState.BAD_SIGNAL) {
                Log.d(TAG, "ignore repeated VIDEO_UNAVAILABLE_REASON_UNKNOWN");
                return;
            } else {
                mPlayerState = PlayerState.BAD_SIGNAL;
            }
        } else if (reason == TvInputManager.VIDEO_UNAVAILABLE_REASON_AUDIO_ONLY) {
            mPlayerState = PlayerState.AUDIO_ONLY;
        } else {
            mPlayerState = PlayerState.NOT_SUPPORT;
        }
        Log.d(TAG, "notifyVideoUnavailable: " + reason);
        super.notifyVideoUnavailable(reason);
        if (!Utils.isGtvEnabled(mContext) && mOverlayView != null) {
            mOverlayView.setImageVisibility(true);
            mOverlayView.setTextVisibility(true);
        }
        if (isHdmiDevice) {
            checkHdmiInfoOnVideoUnavailable();
        }
    }

    @Override
    public void notifyContentAllowed() {
        mPlayerState = PlayerState.PLAYING;
        super.notifyContentAllowed();
    }

    public void notifyContentBlocked(@NonNull TvContentRating rating) {
        mPlayerState = PlayerState.BLOCKED;
        super.notifyContentBlocked(rating);
    }

    @Override
     public boolean onSetSurface(Surface surface) {
        if (surface == null) {
            isSurfaceAlive = false;

            setOverlayViewEnabled(false);
            if (mOverlayView != null) {
                mOverlayView.releaseResource();
                mOverlayView = null;
            }
        } else {
            isSurfaceAlive = true;
        }

        return false;
     }

    @Override
    public void onRelease() {
        Log.d(TAG, "onRelease");
        mSessionHandler.removeCallbacksAndMessages(null);
        if (mSessionHandler == null)
            return;
        Message msg = mSessionHandler.obtainMessage(MSG_DO_RELEASE);
        mSessionHandler.removeMessages(msg.what);
        msg.sendToTarget();
    }

    public void hideUI() {
        if (mOverlayView != null) {
            mOverlayView.setImageVisibility(false);
            mOverlayView.setTextVisibility(false);
            mOverlayView.setSubtitleVisibility(false);
        }
    }

    private void setAudiodMute(boolean mute) {
        Log.d(TAG, "setAudiodMute="+mute);
        if (getDeviceId() == DroidLogicTvUtils.DEVICE_ID_ADTV) {
            mTvControlManager.SetAudioMute(mute ? 1 : 0);
        }
    }

    public void openTvAudio (int type){
        mDroidAudioManager.openTvAudio(type);
    }

    public void handleAdtvAudioEvent (int cmd, int param1, int param2){
        mDroidAudioManager.setAudioCmdParam(cmd, param1, param2, 0);
    }

    public void setParameters(String arg) {
        mAudioManager.setParameters(arg);
    }

    public String getParameters(String arg) {
        return mAudioManager.getParameters(arg);
    }

    @Override
    public boolean handleMessage(Message msg) {
        if (!isSurfaceAlive) {
            if (msg.what != MSG_DO_RELEASE && msg.what != MSG_AUDIO_MUTE) {
                return false;
            }
        }

        switch (msg.what) {
            case MSG_REGISTER_BROADCAST:
                    IntentFilter intentFilter = new IntentFilter();
                    intentFilter.addAction(Intent.ACTION_SCREEN_OFF);
                    intentFilter.addAction(Intent.ACTION_SCREEN_ON);
                    intentFilter.addAction(ACTION_AUDIO_FORMAT_CHANGE);
                    mContext.registerReceiver(mBroadcastReceiver, intentFilter,
                        2/*Context.RECEIVER_EXPORTED*/ | Context.RECEIVER_VISIBLE_TO_INSTANT_APPS);
                break;
            case MSG_DO_PRI_CMD:
                if (isHdmiDevice && DroidLogicTvUtils.ACTION_TIF_SHOW_DOLBY_VISION.equals((String)msg.obj)) {
                    showDolbyVisionInitiativelyFor3s();
                }
                doAppPrivateCmd((String)msg.obj, msg.getData());
                break;
            case MSG_SUBTITLE_SHOW:
                if (mOverlayView != null) {
                    mOverlayView.setSubtitleVisibility(true);
                }
                break;
            case MSG_SUBTITLE_HIDE:
                if (mOverlayView != null) {
                    mOverlayView.setSubtitleVisibility(false);
                }
                break;
            case MSG_DO_RELEASE:
                doRelease();
                break;
            case MSG_AUDIO_MUTE:
                long startTime = SystemClock.uptimeMillis();
                setAudiodMute(msg.arg1 == 0);
                if (DEBUG) Log.d(TAG, "setAudiodMute used " + (SystemClock.uptimeMillis() - startTime) + " ms");
                break;
            case MSG_IMAGETEXT_SET:
                if (mOverlayView != null) {
                    mOverlayView.setImageVisibility(true);
                    mOverlayView.setTextVisibility(true);
                }
                break;
            case MSG_IMAGETEXT_RESET:
                if (mOverlayView != null) {
                    mOverlayView.setImageVisibility(false);
                    mOverlayView.setTextVisibility(false);
                }
                break;
            case MSG_UPDATE_HDMI_HDR:
                checkHdmiHdrInfo();
                break;
            case MSG_UPDATE_HDMI_AUDIO_FORMAT:
                checkHdmiAudioFormat();
                break;
            case MSG_CLEAR_INFO:
                clearInfo();
                break;
            case MSG_SHOW_DOLBY_VSION:
                dealDolbyVisionDisplay(msg.arg1, msg.arg2, msg.obj);
                break;
        }
        return false;
    }

    /****************************** HDMI CEC PART ************************************************/

    /**
     * Only in here should the TvInput switch to the active source generally.
     * In the previous design way, lots of places including LiveTv,DroidTvSettings,TvInput etc.
     * does portSelect or deviceSelect, and in the selectHdmiDevice method of DroidHdmiCecManager,
     * lots of if-else is used. And there are still issues come out today or tomorrow, especailly
     * for projects like amazon which does not use aml LiveTv apps.
     * The most important idea of refactoring the code is that the control logic should be high
     * aggregated and much simple, and only in this way it could be easy to maintain.
     */
    @Override
    public void onSetMain(boolean isMain) {

        Log.d(TAG, "onSetMain, isMain " + isMain + " input " + mInputId + " seq " + getSessionId());

        mDroidLogicHdmiCecManager.onSetMain(isMain, mInputId, mDeviceId, getSessionId());
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        Log.v(TAG, "onKeyUp: " + keyCode);
        if (!isHdmiDevice) {
            return false;
        }
        String inputId = mInputId;
        if (mTvInputInfo != null && mTvInputInfo.getParentId() != null) {
            inputId = mTvInputInfo.getParentId();
        }
        if (mDroidLogicHdmiCecManager.getHdmiDeviceInfo(inputId) == null) {
            if (DEBUG) {
                Log.d(TAG, "no send key for no hdmi device " + inputId);
            }
            return false;
        }
        return mDroidLogicHdmiCecManager.sendKeyEvent(keyCode, false);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        Log.v(TAG, "onKeyDown: " + keyCode);
        if (!isHdmiDevice) {
            return false;
        }
        String inputId = mInputId;
        if (mTvInputInfo != null && mTvInputInfo.getParentId() != null) {
            inputId = mTvInputInfo.getParentId();
        }
        if (mDroidLogicHdmiCecManager.getHdmiDeviceInfo(inputId) == null) {
            if (DEBUG) {
                Log.d(TAG, "no send key for no hdmi device " + inputId);
            }
            return false;
        }
        return mDroidLogicHdmiCecManager.sendKeyEvent(keyCode, true);
    }

    /****************************** HDMI CEC PART ************************************************/

    @Override
    public void onHdrInfoChange(int newHdrInfo) {
        Log.d(TAG, "onHdrInfoChange: hdr info is: " + newHdrInfo);
        String newHdrtype = Utils.isGtvEnabled(mContext) ? getGtvHdmiHdrInfo(newHdrInfo) : getHdmiHdrInfo(newHdrInfo);
        if (!TextUtils.equals(newHdrtype, mHdmiHdrInfo)) {
            mHdmiHdrInfo = newHdrtype;
            if (mSessionHandler != null) {
                mSessionHandler.removeMessages(MSG_UPDATE_HDMI_HDR);
                mSessionHandler.sendEmptyMessageDelayed(MSG_UPDATE_HDMI_HDR, 0);
            } else {
                Log.d(TAG, "onHdrInfoChange: mSessionHandler is null.");
            }
        } else {
            //Log.d(TAG, "onHdrInfoChange: same hdr info.");
        }
    }

    //add for get hdmi info
    private void checkHdmiInfoOnVideoAvailable() {
        Log.d(TAG, "checkHdmiInfoOnVideoAvailable");
        if (mSessionHandler != null) {
            mSessionHandler.removeMessages(MSG_UPDATE_HDMI_AUDIO_FORMAT);
            mSessionHandler.removeMessages(MSG_CLEAR_INFO);
            mSessionHandler.removeMessages(MSG_DISPLAY_PERIOD);
            mSessionHandler.sendEmptyMessageDelayed(MSG_UPDATE_HDMI_AUDIO_FORMAT, MSG_DELAY_PERIOD);
        }
    }

    private void checkHdmiInfoOnVideoUnavailable() {
        Log.d(TAG, "checkHdmiInfoOnVideoUnavailable");
        if (mSessionHandler != null) {
            mSessionHandler.removeMessages(MSG_UPDATE_HDMI_AUDIO_FORMAT);
            mSessionHandler.removeMessages(MSG_CLEAR_INFO);
            mSessionHandler.removeMessages(MSG_DISPLAY_PERIOD);
            mSessionHandler.sendEmptyMessageDelayed(MSG_CLEAR_INFO, MSG_DELAY_PERIOD);
        }
    }

    private void sendHdmiHdrInfoByTif(String hdrInfo) {
        if (mSystemControlManager.getPropertyBoolean("vendor.sys.tv.DolbyVision", false)) {
            hdrInfo = "DOVI";
        }
        Bundle bundle = new Bundle();
        bundle.putString(DroidLogicTvUtils.SIG_INFO_HDMI_HDR, hdrInfo);
        notifySessionEvent(DroidLogicTvUtils.SIG_INFO_HDMI_HDR, bundle);
    }

    public void updatePassthroughInputSignalInfo(String resolution, int reserved) {
        mVideoFrameRate = reserved;
        try {
            Pattern pattern = Pattern.compile("(\\d+)X(\\d+)([PI])?");
            Matcher matcher = pattern.matcher(resolution);
            if (matcher.find()) {
                mVideoWidth = Integer.parseInt(matcher.group(1));
                mVideoHeight = Integer.parseInt(matcher.group(2));
                notifyPassthroughVideoTrack();
            }
        } catch (Exception e) {
            Log.i(TAG,"updatePassthroughInputSignalInfo fail");
        }
    }

    private void notifyPassthroughVideoTrack() {
        Log.i(TAG,"notifyPassthroughVideoTrack mHdmiHdrInfo " + mHdmiHdrInfo);
        List<TvTrackInfo> tracks = new ArrayList<>();
        TvTrackInfo.Builder track = new TvTrackInfo.Builder(TvTrackInfo.TYPE_VIDEO, "id_video");
        Bundle bundle = new Bundle();
        track.setVideoWidth(mVideoWidth);
        track.setVideoHeight(mVideoHeight);
        track.setVideoFrameRate(mVideoFrameRate);
        bundle.putString(EXTRA_KEY_VIDEO_HDR_INFO_INDICATION, mHdmiHdrInfo);
        track.setExtra(bundle);
        mPassthroughVideoTrack = track.build();
        tracks.add(mPassthroughVideoTrack);
        if (mPassthroughAudioTrack != null) {
            tracks.add(mPassthroughAudioTrack);
        }
        if (tracks.size() > 0) {
            if (DEBUG) Log.d(TAG, "notify Tracks["+tracks.size()+"]");
            notifyTracksChanged(tracks);
            notifyTrackSelected(TvTrackInfo.TYPE_VIDEO, "id_video");
        }
    }

    public static final String DTS_INFO_INDICATION = "dts";
    public static final String DTS_X_INFO_INDICATION = "dts_x";
    public static final String DTS_HD_INFO_INDICATION = "dts_hd";
    public static final String DTS_HD_MASTER_AUDIO_INFO_INDICATION = "dts_hd_master_audio";
    public static final String DTS_EXPRESS_INFO_INDICATION = "dts_express";

    private void notifyPassthroughAudioTrack(int audioFormatValue, String audioFormat) {
        List<TvTrackInfo> tracks = new ArrayList<>();
        TvTrackInfo.Builder track = new TvTrackInfo.Builder(TvTrackInfo.TYPE_AUDIO, "id_audio");
        Bundle bundle = new Bundle();
        if (audioFormatValue >= 12 && audioFormatValue <= 15) {
            bundle.putString(EXTRA_KEY_SURROUND_SOUND_INFO_INDICATION, "dolby_atmos");
        } else if (audioFormatValue >= 17 && audioFormatValue <= 20 || audioFormat.equals(FLAG_AUDIO_FORMAT_DOLBY)) {
            bundle.putString(EXTRA_KEY_SURROUND_SOUND_INFO_INDICATION, "dolby_audio");
        }
        String dtsIndication = null;
        switch (audioFormatValue) {
            case 1: // DTS Express
                dtsIndication = DTS_EXPRESS_INFO_INDICATION;
                break;
            case 3: // DTS
                dtsIndication = DTS_INFO_INDICATION;
                break;
            case 5: // DTS-HD
                dtsIndication = DTS_HD_INFO_INDICATION;
                break;
            case 8: // DTS-HD Master Audio
                dtsIndication = DTS_HD_MASTER_AUDIO_INFO_INDICATION;
                break;
            case 23: // DTS:X
                dtsIndication = DTS_X_INFO_INDICATION;
                break;
            default:
                break;
        }

        if (dtsIndication != null) {
            bundle.putString(EXTRA_KEY_SURROUND_SOUND_INFO_INDICATION, dtsIndication);
        }
        track.setExtra(bundle);
        mPassthroughAudioTrack = track.build();
        tracks.add(mPassthroughAudioTrack);
        if (mPassthroughVideoTrack != null) {
            tracks.add(mPassthroughVideoTrack);
        }
        if (tracks.size() > 0) {
            if (DEBUG) Log.d(TAG, "notify Tracks["+tracks.size()+"]");
            notifyTracksChanged(tracks);
            notifyTrackSelected(TvTrackInfo.TYPE_AUDIO, "id_audio");
        }
    }

    private void sendHdmiAudioFormatByTif(String audioFormat) {
        Bundle bundle = new Bundle();
        bundle.putString(DroidLogicTvUtils.SIG_INFO_HDMI_AUDIO_FORMAT, audioFormat);
        notifySessionEvent(DroidLogicTvUtils.SIG_INFO_HDMI_AUDIO_FORMAT, bundle);
    }

    private String getHdmiHdrInfo(int newHdrTypeInfo) {
        String result = null;
        switch (newHdrTypeInfo) {
            case 0:
                result = "UNKNOWN";
                break;
            case 1:
                result = "HDR10";
                break;
            case 2:
                result = "HDR10PLUS";
                break;
            case 3:
                result = "DOVI";
                break;
            case 4:
                result = "PRIMESL";
                break;
            case 5:
                result = "HLG";
                break;
            case 6:
                result = "SDR";
                break;
            case 7:
                result = "MVC";
                break;
            default:
                result = "UNKOWN";
                break;
        }
        return result;
    }

    /*
    *PCM audios require  display PCM
    *DD  audios require display Dolby Digital
    *DDP audios require display Dolby Digital Plus
    *DTS  audios require display DTS
    *DTS HD audios require display DTS HD
    */
    private String getHdmiAudioFormat() {
        String result = null;
        String formatInfo = getParameters("HDMIIN Audio Type");
        int audioFormat = parseFirstValidIntegerByPattern(formatInfo);
        switch (audioFormat) {
            case 0:
                result = "PCM";
                break;
            case 1:
                result = "Dolby Digital";
                break;
            case 2:
                result = "Dolby Digital Plus";
                break;
            case 3:
                result = "DTS";
                break;
            case 4:
                result = "DTS HD";
                break;
            case 5:
                result = "TRUE HD";
                break;
            default:
                break;
        }
        return result;
    }

    private String getGtvHdmiHdrInfo(int newHdrTypeInfo) {
        String result = null;
        switch (newHdrTypeInfo) {
            case 0:
                result = "no_info";
                break;
            case 1:
                result = "hdr10";
                break;
            case 2:
                result = "hdr10plus";
                break;
            case 3:
                result = "dolby_vision";
                break;
            case 4:
                result = "PRIMESL";
                break;
            case 5:
                result = "hlg";
                break;
            case 6:
                result = "sdr";
                break;
            case 7:
                result = "MVC";
                break;
            default:
                result = "UNKNOWN";
                break;
        }
        return result;
    }

    private void checkHdmiHdrInfo() {
        if (mHdmiHdrInfo != null) {
            if (Utils.isGtvEnabled(mContext) && isHdmiDevice) {
                notifyPassthroughVideoTrack();
            } else {
                sendHdmiHdrInfoByTif(mHdmiHdrInfo);
                checkDolbyVisionStatus(mHdmiHdrInfo);
            }
        }
    }

    public void resetHdmiHdrInfo(int hdrType) {
        mHdmiHdrInfo = getHdmiHdrInfo(hdrType);
        checkHdmiHdrInfo();
    }

    private void checkHdmiAudioFormat() {
        String hdmiAudioFormat = getHdmiAudioFormat();
        if (!TextUtils.equals(hdmiAudioFormat, mHdmiAudioFormatInfo)) {
            mHdmiAudioFormatInfo = hdmiAudioFormat;
            sendHdmiAudioFormatByTif(hdmiAudioFormat);
        }
        if (mSessionHandler != null) {
            mSessionHandler.removeMessages(MSG_UPDATE_HDMI_AUDIO_FORMAT);
            mSessionHandler.sendEmptyMessageDelayed(MSG_UPDATE_HDMI_AUDIO_FORMAT, MSG_DELAY_PERIOD);
        }
    }

    private void clearInfo() {
        mHdmiHdrInfo = null;
        mHdmiAudioFormatInfo = null;
        sendHdmiHdrInfoByTif(null);
        sendHdmiAudioFormatByTif(null);
    }

    private int parseFirstValidIntegerByPattern(String info) {
        int result = -1;
        try {
            String regEx="[0-9]+";
            Pattern p = Pattern.compile(regEx);
            Matcher m = p.matcher(info);
            if (m.find()) {
              result = Integer.valueOf(m.group(0));
            } else {
                Log.d(TAG, "parseFirstValidIntergerByPattern not matched");
            }
        } catch (Exception e) {
            Log.d(TAG, "parseFirstValidIntergerByPattern Exception = " + e.getMessage());
        }
        return result;
    }

    private void checkDolbyVisionStatus(String hdmiHdr) {
        if (mSessionHandler != null) {
            mSessionHandler.removeMessages(MSG_SHOW_DOLBY_VSION);
            mCheckDolbyVisonCount = 0;
            mSessionHandler.sendMessageDelayed(mSessionHandler.obtainMessage(MSG_SHOW_DOLBY_VSION, 0, 2, null), 0);//use arg2 to control display
            mSessionHandler.sendMessageDelayed(mSessionHandler.obtainMessage(MSG_SHOW_DOLBY_VSION, 1, 0, hdmiHdr), 0);//use arg1 to start deal display
        }
    }

    /*
    * arg1 = 1 means start to deal
    * arg2 = 1 means display, arg2 = 2 means hide
    */
    private void dealDolbyVisionDisplay(int arg1, int arg2, Object obj) {
        if (DEBUG) {
            Log.d(TAG, "dealDolbyVisionDisplay arg1 = " + arg1 + ", arg2 = " + arg2 + ", obj = " + obj);
        }
        if (arg1 == 1) {
            String hdmiHdr = (String)obj;
            if (isDolbyVisionType(hdmiHdr)) {
                if (mSessionHandler != null) {
                    mSessionHandler.removeMessages(MSG_SHOW_DOLBY_VSION);
                    mSessionHandler.sendMessageDelayed(mSessionHandler.obtainMessage(MSG_SHOW_DOLBY_VSION, 0, 1, null), 0);
                    mSessionHandler.sendMessageDelayed(mSessionHandler.obtainMessage(MSG_SHOW_DOLBY_VSION, 0, 2, null), MSG_DISPLAY_PERIOD);
                }
            }
        }
        if (arg2 == 1) {
            if (mOverlayView != null) {
                if (!mOverlayView.isDoblyVisionVisible()) {
                    //mOverlayView.setDoblyVisionVisibility(true);
                }
            }
        } else if (arg2 == 2) {
            if (mOverlayView != null) {
                if (mOverlayView.isDoblyVisionVisible()) {
                    mOverlayView.setDoblyVisionVisibility(false);
                }
            }
        }
    }

    private boolean isDolbyVisionType(String hdmiHdr) {
        return "DOVI".equals(hdmiHdr) || mSystemControlManager.getPropertyBoolean("vendor.sys.tv.DolbyVision", false);
    }

    public void showDolbyVisionInitiativelyFor3s() {
        if (mHdmiHdrInfo != null && isDolbyVisionType(mHdmiHdrInfo)) {
            if (mOverlayView.isDoblyVisionVisible()) {
                //reset timeout
                mSessionHandler.removeMessages(MSG_SHOW_DOLBY_VSION);
                mSessionHandler.sendMessageDelayed(mSessionHandler.obtainMessage(MSG_SHOW_DOLBY_VSION, 0, 2, null), MSG_DISPLAY_PERIOD);
            } else {
                checkDolbyVisionStatus(mHdmiHdrInfo);
            }
        }
    }

    public boolean isRatingBlocked(TvContentRating rating) {
        List<TvContentRating> blockedRatings = mTvInputManager.getBlockedRatings();
        for (TvContentRating blockedRating : blockedRatings) {
            if (rating.contains(blockedRating)) {
                if (rating.getSubRatings() != null && blockedRating.getSubRatings() == null)
                    continue; //sub rating can only be locked by sub rating
                return true;
            }
        }
        return false;
    }

    protected boolean retune() {
        int source = getDeviceId();
        Log.d(TAG, "retune source " + source);
        mTvControlManager.StartTv();
        mTvControlManager.SetSourceInput(TvControlManager.SourceInput.fromInt(source));
        return true;
    }

    @Override
    public void onTvserverRestart() {
        retune();
    }
}

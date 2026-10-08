# TODO change to Android.bp.
# currently only support build check on aml device.
ifeq ($(AMLOGIC_PRODUCT),true)

LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)

LOCAL_MULTILIB := both
LOCAL_MODULE_TAGS := optional

LOCAL_SRC_FILES := $(call all-java-files-under, src)

LOCAL_SRC_FILES += src/com/droidlogic/tvinput/services/ITvScanService.aidl
LOCAL_SRC_FILES += src/com/droidlogic/tvinput/services/IUpdateUiCallbackListener.aidl
LOCAL_SRC_FILES += src/com/android/tv/droidlogic/tvtest/ITvTestService.aidl
LOCAL_SRC_FILES += src/com/android/tv/droidlogic/tvtest/ITvTestCallbackListener.aidl

LOCAL_CERTIFICATE := platform
LOCAL_PACKAGE_NAME := DroidLogicTvInput

LOCAL_PROGUARD_ENABLED := disabled

LOCAL_REQUIRED_MODULES := droidlogic.software.core droidlogic.tv.software.core
LOCAL_JAVA_LIBRARIES := droidlogic.software.core droidlogic.tv.software.core
LOCAL_USES_LIBRARIES := droidlogic.software.core droidlogic.tv.software.core

LOCAL_AAPT_FLAGS := --no-resource-deduping

LOCAL_STATIC_JAVA_LIBRARIES := \
    vendor.amlogic.hardware.tvserver-V1-java \
    androidx-constraintlayout_constraintlayout \
    droidlogic-tvinput_dtvkit_controller \
    droidlogic-tvinput_hdmi_inputswitch

LOCAL_JNI_SHARED_LIBRARIES := \
    libjnidtvepgscanner \
    libjnifont

ifeq ($(PRODUCT_SUPPORT_HDMI_INPUT_SWITCH), true)
    LOCAL_JNI_SHARED_LIBRARIES += libhdmi_input_switch_bridge
endif

LOCAL_REQUIRED_MODULES := libsubtitlemanager_jni
LOCAL_VENDOR_MODULE := true

include $(BUILD_PACKAGE)

include $(CLEAR_VARS)
LOCAL_MODULE := droidlogic-tvinput_dtvkit_controller
LOCAL_MODULE_CLASS := JAVA_LIBRARIES
LOCAL_MODULE_TAGS := optional
LOCAL_SDK_VERSION := current
LOCAL_SRC_FILES := libs/dtvkit_controller.jar
LOCAL_MODULE_SUFFIX := $(COMMON_JAVA_PACKAGE_SUFFIX)
LOCAL_UNINSTALLABLE_MODULE := true
LOCAL_LICENSE_KINDS := SPDX-license-identifier-Apache-2.0
LOCAL_LICENSE_CONDITIONS := notice
include $(BUILD_PREBUILT)

include $(CLEAR_VARS)
LOCAL_MODULE := droidlogic-tvinput_hdmi_inputswitch
LOCAL_MODULE_CLASS := JAVA_LIBRARIES
LOCAL_MODULE_TAGS := optional
LOCAL_SDK_VERSION := current
LOCAL_SRC_FILES := libs/hdmi_inputswitch.jar
LOCAL_MODULE_SUFFIX := $(COMMON_JAVA_PACKAGE_SUFFIX)
LOCAL_UNINSTALLABLE_MODULE := true
LOCAL_LICENSE_KINDS := SPDX-license-identifier-Apache-2.0
LOCAL_LICENSE_CONDITIONS := notice
include $(BUILD_PREBUILT)

include $(call all-makefiles-under,$(LOCAL_PATH))

endif

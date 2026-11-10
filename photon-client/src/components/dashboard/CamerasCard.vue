<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted } from "vue";
import { loadRobotState, robotState, setRobotState } from "@/lib/RobotState";
import { useCameraSettingsStore } from "@/stores/settings/CameraSettingsStore";
import { useStateStore } from "@/stores/StateStore";
import { useSettingsStore } from "@/stores/settings/GeneralSettingsStore";
import { PipelineType } from "@/types/PipelineTypes";
import PhotonCameraStream from "@/components/app/photon-camera-stream.vue";
import PvMaskOverlay from "@/components/common/pv-mask-overlay.vue";
import type { DetectionMask } from "@/types/PipelineTypes";

// photonvision-40: the pipeline's detection mask, drawn over both streams, and edited on either
// while the Mask tab's "Draw on the stream" is on (both show the same image area).
const mask = computed<DetectionMask | undefined>(() => useCameraSettingsStore().currentPipelineSettings.detectionMask);
const setMask = (m: DetectionMask) => useCameraSettingsStore().changeCurrentPipelineSetting({ detectionMask: m }, true);
const maskEditing = computed(() => useStateStore().maskEditing && !useCameraSettingsStore().isDriverMode);

const value = defineModel<number[]>();

// SpectrumJetson (photonvision-50): say when the cameras are idling because the robot is disabled
// (photonvision-49), with a button to run them at full speed for testing.
let robotStateTimer: ReturnType<typeof setInterval> | undefined;
onMounted(() => {
  void loadRobotState();
  robotStateTimer = setInterval(() => void loadRobotState(), 2000);
});
onBeforeUnmount(() => clearInterval(robotStateTimer));

const driverMode = computed<boolean>({
  get: () => useCameraSettingsStore().isDriverMode,
  set: (v) => useCameraSettingsStore().setDriverMode(v)
});

const fpsTooLow = computed<boolean>(() => {
  const currFPS = useStateStore().currentPipelineResults?.fps || 0;
  const targetFPS = useCameraSettingsStore().currentVideoFormat?.fps || 0;
  const driverMode = useCameraSettingsStore().isDriverMode;
  const gpuAccel = useSettingsStore().general.gpuAcceleration !== undefined;
  const isReflective = useCameraSettingsStore().currentPipelineSettings.pipelineType === PipelineType.Reflective;

  return currFPS - targetFPS < -5 && currFPS !== 0 && !driverMode && gpuAccel && isReflective;
});

// Spectrum (photonvision-139): a native camera's real detection rate; the Java fps is only the preview
const nativeFps = computed<number | undefined>(() => useStateStore().currentPipelineResults?.nativeFps);
const nativeLatency = computed<number>(() => useStateStore().currentPipelineResults?.nativeLatency || 0);

const performanceRecommendation = computed<string>(() => {
  if (
    fpsTooLow.value &&
    !useCameraSettingsStore().currentPipelineSettings.inputShouldShow &&
    useCameraSettingsStore().currentPipelineSettings.pipelineType === PipelineType.Reflective
  ) {
    return "HSV thresholds are too broad; narrow them for better performance";
  } else if (fpsTooLow.value && useCameraSettingsStore().currentPipelineSettings.inputShouldShow) {
    return "Stop viewing the raw stream for better performance";
  } else {
    return `${Math.min(Math.round(useStateStore().currentPipelineResults?.latency || 0), 9999)} ms latency`;
  }
});
</script>

<template>
  <v-card color="surface" height="100%" class="d-flex flex-column rounded-12" dark>
    <v-card-title class="justify-space-between align-center pt-1 pb-1 d-flex">
      <span>Cameras</span>
      <v-chip
        v-if="useCameraSettingsStore().currentCameraSettings.isConnected"
        label
        :color="fpsTooLow ? 'error' : 'primary'"
        style="font-size: 1.1rem; padding: 0; margin: 0"
        variant="text"
      >
        <template v-if="nativeFps !== undefined">
          <span class="pr-1" data-testid="native-fps"
            >{{ Math.round(nativeFps) }}&nbsp;FPS detection &ndash; {{ nativeLatency.toFixed(1) }} ms latency</span
          >
        </template>
        <template v-else>
          <span class="pr-1">{{ Math.round(useStateStore().currentPipelineResults?.fps || 0) }}&nbsp;FPS &ndash;</span
          ><span>{{ performanceRecommendation }}</span>
        </template>
      </v-chip>
      <v-chip v-else label variant="text" color="red" style="font-size: 1rem; padding: 0; margin: 0">
        <span class="pr-1"> Camera not connected </span>
      </v-chip>
      <v-switch
        v-model="driverMode"
        :disabled="useCameraSettingsStore().isCalibrationMode || useCameraSettingsStore().pipelineNames.length === 0"
        label="Driver Mode"
        color="primary"
        hide-details="auto"
      />
    </v-card-title>
    <v-alert
      v-if="robotState?.idleNow"
      data-testid="idle-notice"
      class="ml-3 mr-3 mb-2"
      density="compact"
      type="info"
      variant="tonal"
      icon="mdi-sleep"
    >
      Robot disabled: cameras idle at {{ robotState.idleFps }} fps, full speed on enable.
      <template #append>
        <v-btn size="small" variant="text" @click="setRobotState({ idleWhileDisabled: false })">Full speed</v-btn>
      </template>
    </v-alert>
    <div
      v-if="nativeFps !== undefined && useCameraSettingsStore().currentCameraSettings.isConnected"
      data-testid="preview-label"
      class="ml-3 mr-3 mb-1 text-caption text-medium-emphasis"
    >
      Preview {{ Math.round(useStateStore().currentPipelineResults?.fps || 0) }} fps (screen only; detection runs at
      {{ Math.round(nativeFps) }} fps)
    </div>
    <v-divider class="ml-3 mr-3" />
    <v-row class="stream-viewer-container pa-3 align-center">
      <v-col v-if="value?.includes(0)" class="stream-view">
        <pv-mask-overlay :model-value="mask" :editing="maskEditing" @update:model-value="setMask">
          <photon-camera-stream
            id="input-camera-stream"
            :camera-settings="useCameraSettingsStore().currentCameraSettings"
            stream-type="Raw"
            style="width: 100%; height: auto"
          />
        </pv-mask-overlay>
      </v-col>
      <v-col v-if="value?.includes(1)" class="stream-view">
        <pv-mask-overlay :model-value="mask" :editing="maskEditing" @update:model-value="setMask">
          <photon-camera-stream
            id="output-camera-stream"
            :camera-settings="useCameraSettingsStore().currentCameraSettings"
            stream-type="Processed"
            style="width: 100%; height: auto"
          />
        </pv-mask-overlay>
      </v-col>
    </v-row>
  </v-card>
</template>

<style scoped>
.stream-viewer-container {
  display: flex;
  justify-content: center;
}
.stream-view {
  max-width: 500px;
}
@media only screen and (max-width: 512px) {
  .stream-view {
    min-width: 80%;
  }
}
</style>

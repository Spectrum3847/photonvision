/*
 * Copyright (C) Photon Vision.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package org.photonvision.common.dataflow.websocket;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.photonvision.common.dataflow.CVPipelineResultConsumer;
import org.photonvision.common.dataflow.DataChangeService;
import org.photonvision.common.dataflow.events.OutgoingUIEvent;
import org.photonvision.common.logging.LogGroup;
import org.photonvision.common.logging.Logger;
import org.photonvision.common.util.SerializationUtils;
import org.photonvision.vision.pipeline.result.CVPipelineResult;
import org.photonvision.vision.pipeline.result.CalibrationPipelineResult;
import org.photonvision.vision.pipeline.result.FocusPipelineResult;

public class UIDataPublisher implements CVPipelineResultConsumer {
    private static final Logger logger = new Logger(UIDataPublisher.class, LogGroup.VisionModule);

    private final String uniqueName;
    private long lastUIResultUpdateTime = 0;

    // SpectrumJetson (photonvision-139): {native fps, native latency ms}, each -1 when not native
    private volatile java.util.function.Supplier<double[]> nativeStats = () -> null;

    public UIDataPublisher(String uniqueName) {
        this.uniqueName = uniqueName;
    }

    /** The camera's native detection stats, shown as the real rate (the UI fps is the preview's). */
    public void setNativeStats(java.util.function.Supplier<double[]> nativeStats) {
        this.nativeStats = nativeStats;
    }

    @Override
    public void accept(CVPipelineResult result) {
        long now = System.nanoTime() / 1_000_000; // SpectrumJetson (photonvision-65): monotonic

        // only update the UI at 10hz
        if (lastUIResultUpdateTime + 1000.0 / 10.0 > now) return;
        // Spectrum (pv-perf): no web UI open, nobody to send it to
        if (org.photonvision.vision.processes.ClockThrottle.uiClients() == 0) return;

        Map<String, Object> dataMap = new HashMap<>();
        dataMap.put("sequenceID", result.sequenceID);
        dataMap.put("fps", result.fps);
        dataMap.put("latency", result.getLatencyMillis());
        double[] nat = nativeStats.get();
        if (nat != null && nat[0] >= 0) {
            dataMap.put("nativeFps", nat[0]);
            dataMap.put("nativeLatency", nat[1]);
        }
        List<Map<String, Object>> uiTargets = new ArrayList<>(result.targets.size());

        // We don't actually need to send targets during calibration and it can take up a lot (up to
        // 1.2Mbps for 60 snapshots) of target results with no pitch/yaw/etc set
        if (!(result instanceof CalibrationPipelineResult)) {
            for (var t : result.targets) {
                uiTargets.add(t.toHashMap());
            }
        }

        dataMap.put("targets", uiTargets);
        dataMap.put("classNames", result.objectDetectionClassNames);

        // Only send Multitag Results if they are present, similar to 3d pose
        if (result.multiTagResult.isPresent()) {
            var multitagData = new HashMap<String, Object>();
            multitagData.put(
                    "bestTransform",
                    SerializationUtils.transformToHashMap(result.multiTagResult.get().estimatedPose.best));
            multitagData.put(
                    "bestReprojectionError", result.multiTagResult.get().estimatedPose.bestReprojErr);
            multitagData.put("fiducialIDsUsed", result.multiTagResult.get().fiducialIDsUsed);
            dataMap.put("multitagResult", multitagData);
        }

        Map<String, Map<String, Object>> uiMap = new HashMap<>();
        uiMap.put(uniqueName, dataMap);

        if (result instanceof FocusPipelineResult focusResult) {
            dataMap.put("focus", focusResult.focus);
        }

        DataChangeService.getInstance()
                .publishEvent(OutgoingUIEvent.wrappedOf("updatePipelineResult", uiMap));
        lastUIResultUpdateTime = now;
    }
}

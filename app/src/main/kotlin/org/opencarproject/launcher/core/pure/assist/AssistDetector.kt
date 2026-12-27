package org.opencarproject.launcher.core.pure.assist

import org.opencarproject.launcher.core.model.AssistAlert
import org.opencarproject.launcher.core.model.DriveSample

/**
 * One driver assist. It is fed every GPS fix and returns its alert for as long as it wants to
 * speak; [AssistEngine] decides whether it may, and then calls [onShown].
 */
interface AssistDetector {
    fun update(sample: DriveSample): AssistAlert?
    fun onShown(sample: DriveSample)
}

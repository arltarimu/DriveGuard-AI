package ai.driveguard

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build

fun cameraCapabilities(context: Context): String {
    val manager = context.getSystemService(CameraManager::class.java)
    val candidates = manager.cameraIdList.mapNotNull { id ->
        val characteristics = manager.getCameraCharacteristics(id)
        if (characteristics.get(CameraCharacteristics.LENS_FACING) != CameraCharacteristics.LENS_FACING_BACK) {
            return@mapNotNull null
        }
        val focal = characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
            ?.joinToString() ?: "미보고"
        val physical = characteristics.physicalCameraIds.sorted().joinToString().ifEmpty { "미보고" }
        "ID $id · 초점 거리(mm) $focal · 물리 ID $physical"
    }
    val simultaneous = if (Build.VERSION.SDK_INT >= 30) {
        manager.concurrentCameraIds.joinToString(" / ") { it.sorted().joinToString() }
            .ifEmpty { "보고된 조합 없음" }
    } else "Android 11 이상에서 API 조회 가능"
    return (candidates.ifEmpty { listOf("표시할 후면 카메라가 없습니다") } +
        "동시 카메라 API 보고 · $simultaneous").joinToString("\n\n")
}

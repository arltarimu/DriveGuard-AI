package com.lyne.adas.l1.replay

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/** Pinned Lyne model files validated on recorded footage. They are selected by the user. */
internal enum class ReplayModel(val inputPixels: Int, val byteCount: Int, val sha256: String) {
    STANDARD(320, 3_202_379, "a96e5b079a9db43e6f9f28f44e850db979a613168d9719b603dcdbcb095c4bf6"),
    NANO(256, 3_184_426, "2050dd43042f61e75d8c6507f766836b17b57172ee30971461b28dea0337f84e");

    companion object {
        val labels = listOf("person", "rider", "bicycle", "motorcycle", "autorickshaw", "car", "truck", "bus", "animal")

        fun resolve(size: Int, digest: String): ReplayModel? =
            entries.firstOrNull { it.byteCount == size && it.sha256 == digest }
    }
}

internal class VerifiedReplayModel(val spec: ReplayModel, val bytes: ByteBuffer) {
    companion object {
        fun read(source: InputStream, checkCancellation: () -> Unit = {}): VerifiedReplayModel {
            val maximum = ReplayModel.entries.maxOf { it.byteCount }
            val raw = ByteArray(maximum)
            var read = 0
            while (read < maximum) {
                checkCancellation()
                val count = source.read(raw, read, minOf(64 * 1024, maximum - read))
                if (count == -1) break
                check(count > 0) { "모델 읽기가 중단되었습니다." }
                read += count
            }
            checkCancellation()
            require(read < maximum || source.read() == -1) { "지원하는 모델 파일보다 큽니다." }
            val digest = MessageDigest.getInstance("SHA-256").apply { update(raw, 0, read) }.digest()
            val hex = digest.joinToString("") { "%02x".format(it) }
            val model = requireNotNull(ReplayModel.resolve(read, hex)) { "지원하는 Lyne 모델 파일과 일치하지 않습니다." }
            val direct = ByteBuffer.allocateDirect(read).order(ByteOrder.nativeOrder())
            direct.put(raw, 0, read)
            direct.rewind()
            return VerifiedReplayModel(model, direct)
        }
    }
}

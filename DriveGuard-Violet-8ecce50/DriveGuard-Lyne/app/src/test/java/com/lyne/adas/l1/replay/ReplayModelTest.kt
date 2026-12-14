package com.lyne.adas.l1.replay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ReplayModelTest {
    @Test fun modelIdentityRequiresBothThePinnedDigestAndLength() {
        assertEquals(ReplayModel.STANDARD, ReplayModel.resolve(3_202_379,
            "a96e5b079a9db43e6f9f28f44e850db979a613168d9719b603dcdbcb095c4bf6"))
        assertEquals(ReplayModel.NANO, ReplayModel.resolve(3_184_426,
            "2050dd43042f61e75d8c6507f766836b17b57172ee30971461b28dea0337f84e"))
        assertNull(ReplayModel.resolve(ReplayModel.NANO.byteCount, ReplayModel.STANDARD.sha256))
        assertNull(ReplayModel.resolve(ReplayModel.STANDARD.byteCount, "not-a-supported-hash"))
    }

    @Test fun rejectsOversizedAndUnknownFilesBeforeLoadingTheInterpreter() {
        assertThrows(IllegalArgumentException::class.java) {
            VerifiedReplayModel.read(ByteArray(ReplayModel.STANDARD.byteCount + 1).inputStream())
        }
        assertThrows(IllegalArgumentException::class.java) {
            VerifiedReplayModel.read(ByteArray(ReplayModel.NANO.byteCount).inputStream())
        }
    }
}

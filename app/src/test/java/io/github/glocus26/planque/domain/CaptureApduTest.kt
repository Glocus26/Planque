package io.github.glocus26.planque.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureApduTest {

    @Test
    fun `the code survives the exchange`() {
        val code = CaptureCode.parse("0427")!!
        assertTrue(CaptureApdu.isRequest(CaptureApdu.request))
        assertEquals(code, CaptureApdu.readAnswer(CaptureApdu.answer(code)))
    }

    @Test
    fun `ignores other cards and refusals`() {
        assertFalse(CaptureApdu.isRequest(byteArrayOf(0, 1, 2)))
        assertNull(CaptureApdu.readAnswer(CaptureApdu.refusal))
        assertNull(CaptureApdu.readAnswer("12a4".toByteArray() + byteArrayOf(0x90.toByte(), 0)))
        assertNull(CaptureApdu.readAnswer(ByteArray(0)))
    }
}

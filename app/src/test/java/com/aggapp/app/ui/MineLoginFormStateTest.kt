package com.aggapp.app.ui

import com.aggapp.core.model.Platform
import org.junit.Assert.assertEquals
import org.junit.Test

class MineLoginFormStateTest {

    @Test
    fun platformsKeepPhoneAndSmsCodeStrictlyIsolated() {
        val state = MineLoginForms()
            .withPhone(Platform.TAOBAO, "13800138000")
            .withSmsCode(Platform.TAOBAO, "123456")
            .withPhone(Platform.JD, "13900139000")
            .withSmsCode(Platform.JD, "654321")

        assertEquals("13800138000", state.of(Platform.TAOBAO).phone)
        assertEquals("123456", state.of(Platform.TAOBAO).smsCode)
        assertEquals("13900139000", state.of(Platform.JD).phone)
        assertEquals("654321", state.of(Platform.JD).smsCode)
        assertEquals("", state.of(Platform.SF).phone)
        assertEquals("", state.of(Platform.SF).smsCode)
        assertEquals("", state.of(Platform.RYLL).phone)
        assertEquals("", state.of(Platform.RYLL).smsCode)
    }

    @Test
    fun phoneAndSmsCodeInputsStripWhitespaceAndEnforceBounds() {
        val state = MineLoginForms()
            .withPhone(Platform.SF, " 138-0013 8000 999 \n")
            .withSmsCode(Platform.SF, " 48 29\n10 ")
            .withCaptcha(Platform.RYLL, " Ab 12\n ")

        assertEquals("13800138000", state.of(Platform.SF).phone)
        assertEquals("482910", state.of(Platform.SF).smsCode)
        assertEquals("Ab12", state.of(Platform.RYLL).captcha)
    }

    @Test
    fun clearingSmsCodeOrCaptchaOnlyAffectsTargetPlatform() {
        val initial = MineLoginForms()
            .withPhone(Platform.TAOBAO, "13800138000")
            .withSmsCode(Platform.TAOBAO, "111111")
            .withPhone(Platform.RYLL, "13700137000")
            .withSmsCode(Platform.RYLL, "222222")
            .withCaptcha(Platform.RYLL, "ABCD")

        val afterClearTaobao = initial.clearSmsCode(Platform.TAOBAO)
        assertEquals("13800138000", afterClearTaobao.of(Platform.TAOBAO).phone)
        assertEquals("", afterClearTaobao.of(Platform.TAOBAO).smsCode)
        assertEquals("222222", afterClearTaobao.of(Platform.RYLL).smsCode)

        val afterClearRyllCaptcha = afterClearTaobao.clearCaptcha(Platform.RYLL)
        assertEquals("", afterClearRyllCaptcha.of(Platform.RYLL).captcha)
        assertEquals("222222", afterClearRyllCaptcha.of(Platform.RYLL).smsCode)
    }
}

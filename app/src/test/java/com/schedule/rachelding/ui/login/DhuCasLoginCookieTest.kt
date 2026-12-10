package com.schedule.rachelding.ui.login

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DhuCasLoginCookieTest {

    @Test
    fun mergeCookieHeadersCapturesSubpathJsessionIdWhenRootIsEmpty() {
        // 复现根因：Tomcat 在 /dhu 下发 JSESSIONID，根路径 getCookie 返回空串
        val merged = mergeCookieHeaders(
            "JSESSIONID=dhu-session-123; route=node1",
            "",
            null,
        )
        assertEquals("JSESSIONID=dhu-session-123; route=node1", merged)
    }

    @Test
    fun mergeCookieHeadersPrefersMoreSpecificPathAndDeduplicates() {
        val merged = mergeCookieHeaders(
            "JSESSIONID=from-dhu-path; theme=blue",
            "JSESSIONID=from-root; globalId=42",
        )
        assertEquals("JSESSIONID=from-dhu-path; theme=blue; globalId=42", merged)
    }

    @Test
    fun isDhuLoggedInLandingUrlMatchesHomeAndRejectsAuthOrLogout() {
        assertTrue(isDhuLoggedInLandingUrl("https://jwgl.dhu.edu.cn/dhu/studenthome.jsp"))
        assertTrue(isDhuLoggedInLandingUrl("https://jwgl.dhu.edu.cn/dhu/studenthome.jsp?ticket=ST-123-login"))
        assertTrue(isDhuLoggedInLandingUrl("http://jwgl.dhu.edu.cn/dhu/StudentCourseTable/toPage"))
        assertFalse(isDhuLoggedInLandingUrl("https://jwgl.dhu.edu.cn/dhu/casLogout"))
        assertFalse(isDhuLoggedInLandingUrl("https://jwgl.dhu.edu.cn/dhu/login.jsp"))
        assertFalse(isDhuLoggedInLandingUrl("https://auth.dhu.edu.cn/authserver/login"))
        assertFalse(isDhuLoggedInLandingUrl(""))
        assertFalse(isDhuLoggedInLandingUrl(null))
    }
}

package com.schedule.rachelding.data.dhu

import com.schedule.rachelding.data.TermSpec
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DhuRepositoryTest {

    private lateinit var server: MockWebServer
    private lateinit var memoryStore: InMemorySessionStorage
    private lateinit var repo: DhuRepository

    private class InMemorySessionStorage(var current: DhuSession? = null) : DhuSessionStorage {
        override fun load(): DhuSession? = current
        override fun save(session: DhuSession) {
            current = session
        }

        override fun clear() {
            current = null
        }
    }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        memoryStore = InMemorySessionStorage()
        val client = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
        repo = DhuRepository.forTesting(
            baseUrl = server.url("/dhu").toString().trimEnd('/'),
            storage = memoryStore,
            client = client,
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun verifyAndSaveSessionExtractsStudentCodeAndPersists() = runBlocking {
        val seenPaths = mutableListOf<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                seenPaths += request.path.orEmpty()
                assertEquals("JSESSIONID=abc123", request.getHeader("Cookie"))
                return when (request.path) {
                    "/dhu/micro/checkStudentTypes" -> MockResponse().setBody(
                        """{"success":true,"studentTypes":["STUDENT"]}"""
                    )
                    "/dhu/StudentCourseTable/toPage" -> MockResponse().setBody(
                        """<script>var studentCode = '251310129';$("#changeName2").html("学号：251310129&nbsp;姓名：<font style='color:red'>张三</font>");</script>"""
                    )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        assertFalse(repo.hasSession())
        val res = repo.verifyAndSaveSession("JSESSIONID=abc123")
        assertTrue(res is DhuResult.Ok)
        val session = (res as DhuResult.Ok).data
        assertEquals("251310129", session.studentCode)
        assertEquals("张三", session.studentName)
        assertEquals("JSESSIONID=abc123", memoryStore.load()?.cookieHeader)
        assertTrue(repo.hasSession())
        assertEquals(listOf("/dhu/micro/checkStudentTypes", "/dhu/StudentCourseTable/toPage"), seenPaths)
    }

    @Test
    fun returnsNeedsLoginWhenNoLocalSession() = runBlocking {
        assertTrue(repo.fetchSchedule() is DhuResult.NeedsLogin)
        assertTrue(repo.fetchScores() is DhuResult.NeedsLogin)
        assertTrue(repo.fetchExams() is DhuResult.NeedsLogin)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun returnsNeedsLoginOnSessionStatusTimeoutHeader() = runBlocking {
        memoryStore.save(DhuSession("JSESSIONID=expired", "251310129", "张三", 1L))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("sessionstatus", "timeout")
                .addHeader("relogin", "https://auth.dhu.edu.cn/cas/login")
                .setBody("")
        )
        val res = repo.fetchScores()
        assertTrue(res is DhuResult.NeedsLogin)
    }

    @Test
    fun returnsNeedsLoginOnCasRedirect302() = runBlocking {
        memoryStore.save(DhuSession("JSESSIONID=expired", "251310129", "张三", 1L))
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .addHeader("Location", "https://auth.dhu.edu.cn/cas/login?service=https://jwgl.dhu.edu.cn/dhu/")
        )
        val res = repo.fetchExams()
        assertTrue(res is DhuResult.NeedsLogin)
    }

    @Test
    fun returnsNeedsLoginWhenJsonEndpointReturnsCasHtml() = runBlocking {
        memoryStore.save(DhuSession("JSESSIONID=expired", "251310129", "张三", 1L))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("<!DOCTYPE html><html><title>东华大学统一身份认证</title></html>")
        )
        val res = repo.fetchSchedule()
        assertTrue(res is DhuResult.NeedsLogin)
    }

    @Test
    fun fetchesScheduleScoresAndExamsHappyPath() = runBlocking {
        memoryStore.save(DhuSession("JSESSIONID=valid", "251310129", "张三", 1L))
        val recordedBodies = mutableMapOf<String, String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                recordedBodies[path] = request.body.readUtf8()
                return when (path) {
                    "/dhu/common/semesterSS" -> MockResponse().setBody(
                        """{"success":true,"semesterSS":[{"id":88,"name":"20262027a","current":1}]}"""
                    )
                    "/dhu/StudentCourseTable/getData" -> MockResponse().setBody(
                        """{"success":true,"content":"<table><tr><td>节</td><td>星期一</td></tr><tr><td>一节</td><td rowspan=\"2\">人工智能 1-16周 赵晓鹏 松1450</td></tr><tr><td>二节</td></tr></table>","list":[{"ID":290526,"KCBH":"139965","KCMC":"数据库课程设计","SZBH":"1","XM":"李雪阳","PD":0}]}"""
                    )
                    "/dhu/student/xstj/getXqAfterRxn" -> MockResponse().setBody(
                        """{"success":true,"list":[{"id":88,"semesterNo":"20262027a","current":1}]}"""
                    )
                    "/dhu/grade/gradeAnalysis/showPsersonalGrades" -> MockResponse().setBody(
                        """{"success":true,"list":[{"XNXQMC":"20262027学年第一学期","courseGrades":[{"KCMC":"人工智能","XF":"2","KCXZ":"必修课","CJ":"92","SFJXF":"是","SFJRJD":"是"}]}]}"""
                    )
                    "/dhu/StudentExamQuery/getStudentExam" -> MockResponse().setBody(
                        """{"aaData":[{"KSRQ":"2027-01-08","KSSJD":"08:30-10:30","KCMC":"人工智能","BKXQ":null,"KC":"松1450"}]}"""
                    )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val logs = mutableListOf<String>()
        val sched = repo.fetchSchedule(requested = TermSpec(2026, 1), onLog = { logs += it })
        assertTrue(sched is DhuResult.Ok)
        val fetched = (sched as DhuResult.Ok).data
        assertEquals(1, fetched.schedule.courses.size)
        assertEquals("251310129", fetched.schedule.student.studentId)
        assertEquals("张三", fetched.schedule.student.name)
        assertEquals(2026, fetched.schedule.xnm)
        assertEquals(1, fetched.schedule.term)
        assertEquals(1, fetched.unscheduled.size)
        assertTrue(logs.any { it.contains("数据库课程设计") })
        assertTrue(recordedBodies["/dhu/StudentCourseTable/getData"].orEmpty().contains("yearTermId=88"))
        assertTrue(recordedBodies["/dhu/StudentCourseTable/getData"].orEmpty().contains("yearTermName=20262027a"))

        val scores = repo.fetchScores()
        assertTrue(scores is DhuResult.Ok)
        assertEquals("4.20", (scores as DhuResult.Ok).data.first().gpa)
        assertTrue(recordedBodies["/dhu/grade/gradeAnalysis/showPsersonalGrades"].orEmpty().contains("semester=88"))

        val exams = repo.fetchExams()
        assertTrue(exams is DhuResult.Ok)
        assertEquals("人工智能", (exams as DhuResult.Ok).data.first().course)
        assertTrue(recordedBodies["/dhu/StudentExamQuery/getStudentExam"].orEmpty().contains("currentYerm=20262027a"))
    }

    @Test
    fun returnsErrorOnHttp500() = runBlocking {
        memoryStore.save(DhuSession("JSESSIONID=valid", "251310129", "张三", 1L))
        server.enqueue(MockResponse().setResponseCode(500).setBody("Internal Error"))
        val res = repo.fetchScores()
        assertTrue(res is DhuResult.Error)
    }

    @Test
    fun verifyAndSaveSessionReturnsErrorOnNonCasHtmlWithoutStudentCode() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/dhu/micro/checkStudentTypes" -> MockResponse().setBody(
                    """{"success":true,"studentTypes":["STUDENT"]}"""
                )
                "/dhu/StudentCourseTable/toPage" -> MockResponse().setBody(
                    "<!DOCTYPE html><html><body>无学号</body></html>"
                )
                else -> MockResponse().setResponseCode(404)
            }
        }

        val res = repo.verifyAndSaveSession("JSESSIONID=valid")
        assertTrue(res is DhuResult.Error)
        assertTrue((res as DhuResult.Error).message.contains("未解析到学号"))
        assertFalse(repo.hasSession())
    }

    @Test
    fun verifyAndSaveSessionReturnsNeedsLoginOnCasHtmlFromToPage() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/dhu/micro/checkStudentTypes" -> MockResponse().setBody(
                    """{"success":true,"studentTypes":["STUDENT"]}"""
                )
                "/dhu/StudentCourseTable/toPage" -> MockResponse().setBody(
                    """<!DOCTYPE html><html><title>统一身份认证</title><form action="https://auth.dhu.edu.cn/cas/login"></form></html>"""
                )
                else -> MockResponse().setResponseCode(404)
            }
        }

        val res = repo.verifyAndSaveSession("JSESSIONID=expired")
        assertTrue(res is DhuResult.NeedsLogin)
        assertFalse(repo.hasSession())
    }

    @Test
    fun returnsErrorWhenJsonEndpointReturnsNonCasHtml() = runBlocking {
        memoryStore.save(DhuSession("JSESSIONID=valid", "251310129", "张三", 1L))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("<!DOCTYPE html><html><body>系统维护中</body></html>")
        )
        val res = repo.fetchSchedule()
        assertTrue(res is DhuResult.Error)
    }

    @Test
    fun verifyAndSaveSessionReturnsErrorWhenStorageSaveFails() = runBlocking {
        val failingStorage = object : DhuSessionStorage {
            override fun load(): DhuSession? = null
            override fun save(session: DhuSession) {
                throw IllegalStateException("东华会话加密保存失败")
            }

            override fun clear() = Unit
        }
        val failingRepo = DhuRepository.forTesting(
            baseUrl = server.url("/dhu").toString().trimEnd('/'),
            storage = failingStorage,
            client = OkHttpClient.Builder()
                .followRedirects(false)
                .followSslRedirects(false)
                .build(),
        )
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/dhu/micro/checkStudentTypes" -> MockResponse().setBody(
                    """{"success":true,"studentTypes":["STUDENT"]}"""
                )
                "/dhu/StudentCourseTable/toPage" -> MockResponse().setBody(
                    """<script>var studentCode = '251310129';$("#changeName2").html("学号：251310129&nbsp;姓名：<font style='color:red'>张三</font>");</script>"""
                )
                else -> MockResponse().setResponseCode(404)
            }
        }

        val res = failingRepo.verifyAndSaveSession("JSESSIONID=abc123")
        assertTrue(res is DhuResult.Error)
        assertEquals("东华会话加密保存失败", (res as DhuResult.Error).message)
    }
}

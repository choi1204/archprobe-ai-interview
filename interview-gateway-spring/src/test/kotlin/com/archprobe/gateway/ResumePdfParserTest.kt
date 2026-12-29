package com.archprobe.gateway

import com.archprobe.gateway.service.ResumePdfParserService
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import org.hamcrest.Matchers.hasItem
import org.hamcrest.Matchers.startsWith
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.multipart
import org.springframework.test.web.servlet.post
import tools.jackson.databind.ObjectMapper
import java.io.ByteArrayOutputStream

@SpringBootTest
@AutoConfigureMockMvc
class ResumePdfParserTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    private val parser = ResumePdfParserService()

    private fun pdfOf(vararg lines: String): ByteArray = PDDocument().use { doc ->
        val page = PDPage().also(doc::addPage)
        PDPageContentStream(doc, page).use { content ->
            content.beginText()
            content.setFont(PDType1Font(Standard14Fonts.FontName.HELVETICA), 11f)
            content.setLeading(16f)
            content.newLineAtOffset(50f, 740f)
            lines.forEach { content.showText(it); content.newLine() }
            content.endText()
        }
        ByteArrayOutputStream().also(doc::save).toByteArray()
    }

    private val resumePdf = pdfOf(
        "Jane Doe - Backend Engineer",
        "jane@example.com",
        "PROJECTS",
        "Coupon Issuing Platform (2024.03 - 2025.01)",
        "- Handled 5000 RPS peak traffic with Redis atomic counters",
        "- Published issue events through Kafka to a MySQL ledger",
        "Payment Gateway Isolation",
        "2025.02 ~ 2026.01",
        "- Applied Circuit Breaker and timeout to external API calls",
        "- Reduced p99 latency from 800 ms to 120 ms",
        "EDUCATION",
        "Example University 2015.03 - 2019.02",
        "- Studied database systems and MySQL internals",
    )

    @Test
    fun `업로드한 PDF에서 추출한 프로젝트로 맞춤 세션을 시작한다`() {
        val response = mockMvc.multipart("/api/v1/resume/parse-pdf") {
            file(MockMultipartFile("file", "resume.pdf", "application/pdf", resumePdf))
        }.andExpect {
            status { isOk() }
            jsonPath("$.fileName") { value("resume.pdf") }
            jsonPath("$.pageCount") { value(1) }
            jsonPath("$.projects.length()") { value(2) }
            jsonPath("$.projects[0].title") { value("Coupon Issuing Platform") }
            jsonPath("$.projects[0].detectedSignals") { value(hasItem("Redis")) }
            jsonPath("$.projects[0].detectedSignals") { value(hasItem("Kafka")) }
            jsonPath("$.projects[1].title") { value("Payment Gateway Isolation") }
            jsonPath("$.projects[1].detectedSignals") { value(hasItem("Circuit Breaker")) }
        }.andReturn().response
        val project = objectMapper.readTree(response.getContentAsString(Charsets.UTF_8)).get("projects").get(0)

        mockMvc.post("/api/v1/sessions/resume-custom") {
            contentType = MediaType.APPLICATION_JSON
            content = objectMapper.writeValueAsString(
                mapOf(
                    "projectTitle" to project.get("title").asString(),
                    "resumeText" to project.get("rawExcerpt").asString(),
                )
            )
        }.andExpect {
            status { isCreated() }
            jsonPath("$.scenarioId") { value(startsWith("resume-")) }
            jsonPath("$.scenarioTitle") { value("Coupon Issuing Platform") }
            jsonPath("$.domainBoundary.peakMetric") { value(startsWith("5000 RPS")) }
        }
    }

    @Test
    fun `PDF가 아니거나 비어 있거나 손상된 파일은 400을 반환한다`() {
        listOf("plain text resume".toByteArray(), ByteArray(0), "%PDF-1.7 broken".toByteArray()).forEach { bytes ->
            mockMvc.multipart("/api/v1/resume/parse-pdf") {
                file(MockMultipartFile("file", "resume.pdf", "application/pdf", bytes))
            }.andExpect { status { isBadRequest() } }
        }
    }

    @Test
    fun `10MB를 넘거나 텍스트가 없는 PDF는 거부한다`() {
        val oversized = resumePdf.copyOf(10 * 1024 * 1024 + 1)
        assertThrows(IllegalArgumentException::class.java) { parser.parse("big.pdf", oversized) }
        assertThrows(IllegalArgumentException::class.java) { parser.parse("scan.pdf", pdfOf("")) }
    }

    @Test
    fun `날짜 없는 이력서는 글머리표 위 제목으로 나누고 단순한 글은 한 덩어리로 반환한다`() {
        val undated = parser.parse(
            "undated.pdf",
            pdfOf(
                "Order Service",
                "- Moved order events to Kafka with the outbox pattern",
                "Search Service",
                "- Built an Elasticsearch index serving 3000 RPS",
            ),
        )
        assertEquals(listOf("Order Service", "Search Service"), undated.projects.map { it.title })

        val plain = parser.parse(
            "plain.pdf",
            pdfOf("I run a backend that caches product pages in Redis", "and stores orders in MySQL. Contact: jane@example.com"),
        )
        assertEquals(1, plain.projects.size)
        assertTrue("Redis" in plain.projects.single().detectedSignals)
        assertFalse(plain.projects.single().rawExcerpt.contains("jane@example.com"))
    }
}

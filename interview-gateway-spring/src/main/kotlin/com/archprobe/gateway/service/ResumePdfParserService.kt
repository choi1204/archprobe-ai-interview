package com.archprobe.gateway.service

import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper
import org.springframework.stereotype.Service
import java.text.Normalizer

data class ExtractedResumeProject(
    val title: String,
    val summary: String,
    val detectedSignals: List<String>,
    val rawExcerpt: String,
)

data class ParsedResumeResponse(
    val fileName: String,
    val pageCount: Int,
    val charCount: Int,
    val projects: List<ExtractedResumeProject>,
)

/**
 * 이력서 PDF에서 텍스트를 추출해 맞춤 면접에 쓸 프로젝트 후보(최대 4개)를 나눈다.
 * 파일과 추출 결과는 서버에 저장하지 않는다.
 */
@Service
class ResumePdfParserService {

    private data class Anchor(val start: Int, val title: String)

    fun parse(fileName: String, bytes: ByteArray): ParsedResumeResponse {
        require(bytes.isNotEmpty()) { "빈 파일입니다. 이력서 PDF를 다시 선택해 주세요." }
        require(bytes.size <= MAX_FILE_BYTES) { "PDF는 최대 10MB까지 업로드할 수 있습니다." }
        require(bytes.size >= PDF_MAGIC.size && PDF_MAGIC.indices.all { bytes[it] == PDF_MAGIC[it] }) {
            "PDF 파일만 업로드할 수 있습니다."
        }

        val (pageCount, text) = extractText(bytes)
        val lines = text.lines().map { normalizeLine(it.replace(CONTACT, " ")) }.filter { it.isNotBlank() }
        require(lines.sumOf { it.length } >= MIN_EXCERPT_LENGTH) {
            "PDF에서 읽을 수 있는 텍스트가 부족합니다. 스캔 이미지가 아닌 텍스트 PDF를 업로드해 주세요."
        }
        return ParsedResumeResponse(
            fileName = fileName.substringAfterLast('/').substringAfterLast('\\').ifBlank { "resume.pdf" },
            pageCount = pageCount,
            charCount = text.trim().length,
            projects = extractProjects(lines),
        )
    }

    private fun extractText(bytes: ByteArray): Pair<Int, String> =
        try {
            Loader.loadPDF(bytes).use { doc ->
                val stripper = PDFTextStripper().apply { endPage = MAX_PAGES }
                doc.numberOfPages to stripper.getText(doc)
            }
        } catch (ex: Exception) {
            // 손상된 PDF는 PDFBox 내부에서 IOException 외의 런타임 예외도 던진다
            throw IllegalArgumentException("PDF를 열 수 없습니다. 암호가 걸려 있거나 손상된 파일인지 확인해 주세요.", ex)
        }

    // macOS에서 만든 PDF는 한글 자모가 분리(NFD)돼 있을 수 있다
    private fun normalizeLine(line: String): String =
        Normalizer.normalize(line, Normalizer.Form.NFC).replace(INVISIBLE, " ").replace(WHITESPACE, " ").trim()

    private fun extractProjects(lines: List<String>): List<ExtractedResumeProject> {
        val skipped = skippedSectionFlags(lines)
        val anchors = findDatedOrLabeledAnchors(lines, skipped).ifEmpty { findBulletHeadingAnchors(lines, skipped) }
        val candidates = anchors.mapIndexedNotNull { i, anchor ->
            val limit = anchors.getOrNull(i + 1)?.start ?: lines.size
            val end = (anchor.start + 1 until limit).firstOrNull { skipped[it] || isSectionHeading(lines[it]) } ?: limit
            toProject(anchor.title, lines.subList(anchor.start, end))
        }.filter { it.detectedSignals.isNotEmpty() || METRIC.containsMatchIn(it.rawExcerpt) }

        if (candidates.isEmpty()) return fallbackChunks(lines, skipped)
        // 근거가 많은 후보를 고르되 이력서에 적힌 순서는 유지한다
        return candidates.withIndex()
            .sortedByDescending { (_, p) -> p.detectedSignals.size * 2 + METRIC.findAll(p.rawExcerpt).count() }
            .take(MAX_PROJECTS)
            .sortedBy { it.index }
            .map { it.value }
    }

    /** 학력·자격증처럼 프로젝트가 아닌 섹션에 속한 줄을 표시한다. */
    private fun skippedSectionFlags(lines: List<String>): BooleanArray {
        var skipping = false
        return BooleanArray(lines.size) { i ->
            val heading = headingKey(lines[i])
            if (OTHER_SECTION.matches(heading)) skipping = true
            if (PROJECT_SECTION.matches(heading)) skipping = false
            skipping
        }
    }

    private fun headingKey(line: String): String = line.trim { !it.isLetterOrDigit() }

    private fun isSectionHeading(line: String): Boolean =
        headingKey(line).let { PROJECT_SECTION.matches(it) || OTHER_SECTION.matches(it) }

    private fun isBullet(line: String): Boolean = BULLET.containsMatchIn(line)

    private fun isHeadingLike(line: String): Boolean =
        line.length <= MAX_HEADING_LENGTH && !isBullet(line) && !isSectionHeading(line) && !SENTENCE_END.containsMatchIn(line)

    private fun findDatedOrLabeledAnchors(lines: List<String>, skipped: BooleanArray): List<Anchor> {
        val anchors = mutableListOf<Anchor>()
        lines.forEachIndexed { i, line ->
            if (skipped[i] || !isHeadingLike(line)) return@forEachIndexed
            val labeled = PROJECT_LABEL.containsMatchIn(line)
            if (!labeled && !DATE.containsMatchIn(line)) return@forEachIndexed

            val title = cleanTitle(line)
            val previous = anchors.lastOrNull()
            if (title.any { it.isLetter() }) {
                anchors += Anchor(i, title)
            } else if (previous != null && i - previous.start <= DATE_LINE_DISTANCE) {
                return@forEachIndexed // 바로 위 제목에 딸린 기간 줄
            } else if (i > 0 && !skipped[i - 1] && isHeadingLike(lines[i - 1]) && previous?.start != i - 1) {
                anchors += Anchor(i - 1, cleanTitle(lines[i - 1]))
            } else if (i + 1 < lines.size && isHeadingLike(lines[i + 1])) {
                anchors += Anchor(i, cleanTitle(lines[i + 1]))
            }
        }
        return anchors
    }

    /** 날짜가 없는 이력서: 글머리표 목록 바로 위의 짧은 줄을 프로젝트 제목으로 본다. */
    private fun findBulletHeadingAnchors(lines: List<String>, skipped: BooleanArray): List<Anchor> {
        val fullWidth = lines.maxOf { it.length } * 0.7
        return (0 until lines.size - 1).filter { i ->
            // 앞줄이 폭을 거의 채운 채 문장이 끝나지 않았다면 제목이 아니라 줄바꿈된 문장의 뒷부분이다
            val wrapped = i > 0 && isBullet(lines[i - 1]) && lines[i - 1].length >= fullWidth &&
                !SENTENCE_END.containsMatchIn(lines[i - 1]) && !lines[i].first().isUpperCase()
            !skipped[i] && isHeadingLike(lines[i]) && isBullet(lines[i + 1]) && !wrapped
        }.map { Anchor(it, cleanTitle(lines[it])) }
    }

    private fun fallbackChunks(lines: List<String>, skipped: BooleanArray): List<ExtractedResumeProject> {
        val body = lines.filterIndexed { i, line -> !skipped[i] && !isSectionHeading(line) }
            .takeIf { kept -> kept.sumOf { it.length } >= MIN_EXCERPT_LENGTH } ?: lines
        val total = body.sumOf { it.length }
        var seen = 0
        val chunks = if (total < SPLIT_LENGTH) {
            listOf(body)
        } else {
            body.partition { line -> (seen < total / 2).also { seen += line.length } }.toList()
        }
        return chunks.filter { it.isNotEmpty() }.mapIndexedNotNull { i, chunk ->
            val stack = detectTech(chunk.joinToString("\n")).take(2).joinToString("·")
            val base = if (stack.isEmpty()) "이력서 프로젝트 경험" else "$stack 프로젝트 경험"
            toProject(if (chunks.size > 1) "$base ${i + 1}" else base, chunk)
        }.ifEmpty { listOfNotNull(toProject("이력서 프로젝트 경험", body)) }
    }

    private fun toProject(title: String, block: List<String>): ExtractedResumeProject? {
        val excerpt = block.joinToString("\n").take(MAX_EXCERPT_LENGTH).trim()
        if (excerpt.length < MIN_EXCERPT_LENGTH || title.isBlank()) return null
        val details = block.filter { cleanTitle(it) != title && cleanTitle(it).any(Char::isLetter) }.ifEmpty { block }
        val summary = details.joinToString(" ") { it.replace(BULLET, "") }
        return ExtractedResumeProject(
            title = title.take(MAX_TITLE_LENGTH),
            summary = if (summary.length > MAX_SUMMARY_LENGTH) summary.take(MAX_SUMMARY_LENGTH).trimEnd() + "…" else summary,
            detectedSignals = detectTech(excerpt).take(MAX_SIGNALS),
            rawExcerpt = excerpt,
        )
    }

    private fun cleanTitle(line: String): String =
        line.replace(PROJECT_LABEL, "")
            .replace(DATE, " ")
            .replace(PERIOD_LABEL, "")
            .replace(EMPTY_BRACKETS, " ")
            .replace(WHITESPACE, " ")
            .trim { it.isWhitespace() || it in "|,:;~-–—·•/" }

    private fun detectTech(text: String): List<String> =
        TECH.filter { (_, regex) -> regex.containsMatchIn(text) }.map { it.first }

    private companion object {
        const val MAX_FILE_BYTES = 10 * 1024 * 1024
        const val MAX_PAGES = 30
        const val MAX_PROJECTS = 4
        const val MAX_SIGNALS = 8
        const val MAX_TITLE_LENGTH = 80
        const val MAX_HEADING_LENGTH = 100
        const val MAX_SUMMARY_LENGTH = 140
        const val MAX_EXCERPT_LENGTH = 4000
        const val SPLIT_LENGTH = 1200
        const val DATE_LINE_DISTANCE = 3

        // 맞춤 세션 생성 API의 최소 길이와 같다
        const val MIN_EXCERPT_LENGTH = 30

        val PDF_MAGIC = "%PDF".toByteArray(Charsets.US_ASCII)
        val WHITESPACE = Regex("""\s+""")
        val INVISIBLE = Regex("""[\u0000-\u001F\u00A0\u200B-\u200D\uFEFF]""")
        val CONTACT = Regex("""[\w.+-]+@[\w-]+\.[\w.]+|01[016789][-. ]?\d{3,4}[-. ]?\d{4}""")
        val BULLET = Regex("""^(?:[-*•●○◦▪■▶‣∙·–]\s*|\d{1,2}[.)]\s+(?=.{40}))""")
        val SENTENCE_END = Regex("""(?:다|요|음|함)\.$|[a-z]{2,}\.$""")
        val EMPTY_BRACKETS = Regex("""[(\[]\s*[~\-–—]?\s*[)\]]""")
        val PERIOD_LABEL = Regex("""^(?:기간|수행\s*기간|period|duration)\s*[:：]?""", RegexOption.IGNORE_CASE)
        val PROJECT_LABEL = Regex(
            """^\[?(?:프로젝트|project)\s*(?:명|name)?\s*(?:\d{1,2}\s*[\]:：.)\-]?|[\]:：])\s*(?=\S)""",
            RegexOption.IGNORE_CASE,
        )
        val DATE: Regex = run {
            val month = """(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\.?\s+"""
            val year = """(?:19|20)\d{2}"""
            val point = """(?:$month$year|$year\s*(?:[./-]|년)\s*(?:0?[1-9]|1[0-2])(?!\d)\s*월?(?:\s*[./-]\s*\d{1,2}(?!\d)\.?|\.)?)"""
            val end = """(?:$point|$year(?!\d)|현재|진행\s*중|재직\s*중|present|current|now)"""
            Regex("""(?<![\d,])(?:(?:$point|$year\.?)\s*(?:~|-|–|—|to)\s*$end?|$point|$year\.(?!\d))""", RegexOption.IGNORE_CASE)
        }
        val PROJECT_SECTION = Regex(
            """(?:주요\s*|개인\s*|팀\s*)?프로젝트(?:\s*경험)?|경력(?:\s*사항)?|경험|업무\s*경험|(?:work |professional |project |key |selected )?(?:projects?|experiences?)""",
            RegexOption.IGNORE_CASE,
        )
        val OTHER_SECTION = Regex(
            """학력(?:\s*사항)?|교육(?:\s*이수)?|자격증?|자격\s*사항|수상(?:\s*내역|\s*경력)?|어학|병역|대외\s*활동|보유\s*기술|자기\s*소개|education|(?:technical )?skills|certifications?|awards?|languages?|about(?: me)?|activities""",
            RegexOption.IGNORE_CASE,
        )
        val METRIC = Regex("""\d[\d,.]*\s*(?:만|억)?\s*(?:[rtq]ps(?![a-z])|ms(?![a-z])|%|건|배)""", RegexOption.IGNORE_CASE)

        val TECH: List<Pair<String, Regex>> = listOf(
            "Redis" to """redis|레디스""",
            "Kafka" to """kafka|카프카""",
            "RabbitMQ" to "rabbitmq",
            "SQS" to latin("sqs"),
            "MySQL" to "mysql",
            "MariaDB" to "mariadb",
            "PostgreSQL" to "postgres",
            "Oracle" to "oracle|오라클",
            "MongoDB" to "mongodb",
            "DynamoDB" to "dynamodb",
            "Elasticsearch" to "elasticsearch|opensearch",
            "Circuit Breaker" to """circuit\s*breaker|resilience4j|서킷""",
            "Rate Limit" to """rate\s*-?limit|처리율\s*제한|유량\s*제[어한]""",
            "Outbox" to "outbox|아웃박스",
            "Cache" to """${latin("cache|caching")}|캐시|캐싱""",
            "Batch" to """${latin("batch")}|배치""",
            "Kubernetes" to latin("kubernetes|k8s") + "|쿠버네티스",
            "Spring" to latin("spring") + "|스프링",
            "gRPC" to latin("grpc"),
            "WebSocket" to "websocket|웹소켓",
            "AWS" to latin("aws"),
        ).map { (name, pattern) -> name to Regex(pattern, RegexOption.IGNORE_CASE) }

        fun latin(words: String): String = "(?<![a-z0-9])(?:$words)(?![a-z0-9])"
    }
}

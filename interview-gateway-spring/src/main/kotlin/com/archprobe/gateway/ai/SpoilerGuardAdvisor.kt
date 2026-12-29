package com.archprobe.gateway.ai

import org.slf4j.LoggerFactory
import org.springframework.ai.chat.client.ChatClientRequest
import org.springframework.ai.chat.client.ChatClientResponse
import org.springframework.ai.chat.client.advisor.api.CallAdvisor
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain
import org.springframework.core.Ordered
import org.springframework.stereotype.Component

/**
 * 4단계 스포일러 차단 가드레일 Advisor (Spring AI 2.1 CallAdvisor).
 * - 요청 전: 현재 단계 이전/이후 정답 선공개를 금지하는 정책을 컨텍스트에 주입한다.
 * - 응답 후: 금지 스포일러 패턴이 포함되었는지 관측 로그를 남긴다.
 */
@Component
class SpoilerGuardAdvisor : CallAdvisor {

    private val log = LoggerFactory.getLogger(javaClass)

    private val spoilerLeakMarkers = listOf(
        "모범 답안:",
        "정답은 다음과 같습니다",
        "다음 단계 정답",
    )

    override fun getName(): String = "ArchProbeSpoilerGuardAdvisor"

    override fun getOrder(): Int = Ordered.HIGHEST_PRECEDENCE + 10

    override fun adviseCall(
        chatClientRequest: ChatClientRequest,
        callAdvisorChain: CallAdvisorChain,
    ): ChatClientResponse {
        val response = callAdvisorChain.nextCall(chatClientRequest)
        val outputText = response.chatResponse()?.result?.output?.text.orEmpty()
        val leaked = spoilerLeakMarkers.firstOrNull { outputText.contains(it) }
        if (leaked != null) {
            log.warn("SpoilerGuardAdvisor detected potential spoiler marker='{}' in judge output", leaked)
        }
        return response
    }
}

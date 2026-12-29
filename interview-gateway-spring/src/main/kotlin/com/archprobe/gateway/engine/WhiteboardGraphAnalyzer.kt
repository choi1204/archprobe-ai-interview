package com.archprobe.gateway.engine

import com.archprobe.gateway.domain.CallMode
import com.archprobe.gateway.domain.NodeKind
import com.archprobe.gateway.domain.WhiteboardGraph

enum class FindingSeverity {
    BLOCKER,
    WARNING,
}

data class WhiteboardAuditFinding(
    val code: String,
    val description: String,
    val blocksHldGate: Boolean,
    val severity: FindingSeverity = if (blocksHldGate) FindingSeverity.BLOCKER else FindingSeverity.WARNING,
    val targetNodeId: String? = null,
    val targetEdgeFrom: String? = null,
    val targetEdgeTo: String? = null,
)

class WhiteboardGraphAnalyzer {

    fun analyze(graph: WhiteboardGraph): List<WhiteboardAuditFinding> {
        val findings = mutableListOf<WhiteboardAuditFinding>()
        val nodeById = graph.nodes.associateBy { it.id }

        // 1. 상태 저장소(CACHE / DATABASE / QUEUE) 단일 장애점(SPOF) 탐지 -> 캔버스 해당 노드 주황색 하이라이트
        graph.nodes
            .filter { it.kind in setOf(NodeKind.CACHE, NodeKind.DATABASE, NodeKind.QUEUE) && !it.redundant }
            .forEach { node ->
                findings += WhiteboardAuditFinding(
                    code = "STATEFUL_SPOF",
                    description = "${node.label}(${node.kind}) 노드가 단일 인스턴스로 구성되어 장애 시 전체 경로가 중단됩니다.",
                    blocksHldGate = false,
                    severity = FindingSeverity.WARNING,
                    targetNodeId = node.id,
                )
            }

        // 2. 외부 API 동기 호출에 타임아웃·서킷브레이커 미적용 시 스레드 풀 고갈 위험 차단 -> 해당 연결선 빨간색 하이라이트
        graph.edges
            .filter { edge ->
                val target = nodeById[edge.to]
                edge.callMode == CallMode.SYNC && target?.kind == NodeKind.EXTERNAL_API && !edge.hasTimeoutOrCb
            }
            .forEach { edge ->
                val targetLabel = nodeById[edge.to]?.label ?: edge.to
                findings += WhiteboardAuditFinding(
                    code = "UNGUARDED_EXTERNAL_SYNC_CALL",
                    description = "외부 의존성($targetLabel) 동기 호출에 타임아웃/서킷브레이커가 없어 스레드 풀 고갈 및 지연 전파 위험이 있습니다.",
                    blocksHldGate = true,
                    severity = FindingSeverity.BLOCKER,
                    targetNodeId = edge.to,
                    targetEdgeFrom = edge.from,
                    targetEdgeTo = edge.to,
                )
            }

        // 3. 핵심 데이터 저장소나 캐시 없이 서비스 노드만 존재하는 불완전 HLD 차단
        val hasStorageOrCache = graph.nodes.any {
            it.kind in setOf(NodeKind.DATABASE, NodeKind.CACHE, NodeKind.QUEUE)
        }
        if (!hasStorageOrCache) {
            findings += WhiteboardAuditFinding(
                code = "MISSING_DATA_LAYER",
                description = "아키텍처 보드에 저장소(DATABASE)·캐시(CACHE)·큐(QUEUE) 계층이 하나도 표현되지 않았습니다.",
                blocksHldGate = true,
                severity = FindingSeverity.BLOCKER,
            )
        }

        // 4. 캐시만 있고 영속 DB나 비동기 큐가 없는 경우 유실 경계 경고
        val hasCache = graph.nodes.any { it.kind == NodeKind.CACHE }
        val hasDurableOrQueue = graph.nodes.any { it.kind in setOf(NodeKind.DATABASE, NodeKind.QUEUE) }
        if (hasCache && !hasDurableOrQueue) {
            val cacheNode = graph.nodes.first { it.kind == NodeKind.CACHE }
            findings += WhiteboardAuditFinding(
                code = "CACHE_WITHOUT_DURABLE_LEDGER",
                description = "${cacheNode.label} 단독 구성만으로는 인메모리 유실 시 원장 복구 및 정산 대사가 불가능합니다.",
                blocksHldGate = false,
                severity = FindingSeverity.WARNING,
                targetNodeId = cacheNode.id,
            )
        }

        // 5. 고립된 노드(아무 연결선이 없는 컴포넌트) 탐지
        if (graph.nodes.size >= 2) {
            val connectedIds = graph.edges.flatMap { listOf(it.from, it.to) }.toSet()
            graph.nodes
                .filter { it.id !in connectedIds }
                .forEach { orphan ->
                    findings += WhiteboardAuditFinding(
                        code = "DISCONNECTED_COMPONENT",
                        description = "${orphan.label} 노드가 다른 컴포넌트와 연결되지 않았습니다. 화살표 도구로 요청/데이터 흐름을 연결하세요.",
                        blocksHldGate = false,
                        severity = FindingSeverity.WARNING,
                        targetNodeId = orphan.id,
                    )
                }
        }

        return findings
    }
}

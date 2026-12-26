import { http } from '@/api/client'
import type { AgentTaskExecution } from '@/types'

export interface MissionPlanRequest {
  modelConfigId: number
  message: string
  targetUrl: string
  authorizedScope: string
  authorizationRef: string
  candidateAgentIds: number[]
  priorPlanId?: string
  priorMessages?: { role: 'USER' | 'ASSISTANT'; content: string }[]
}

export interface MissionPlanResponse {
  planId: string | null
  reply: string | null
  suggestedAgentIds: number[]
  stage: string | null
  warnings: string[]
  modelUsed: string | null
  modelStatus: 'RESPONDED' | 'UNAVAILABLE' | 'FAILED' | string
}

export interface RunConversationMessage {
  id: number
  role: 'USER' | 'ASSISTANT' | 'SYSTEM' | string
  content: string
  status: 'SENT' | 'RESPONDED' | 'FAILED' | string
  modelName: string | null
  agentIds: number[]
  createdAt: string
  source?: string | null
}

export interface RunConversationResponse {
  userMessage: RunConversationMessage
  assistantMessage: RunConversationMessage | null
  proposedAgentIds: number[]
  appliedAgentIds: number[]
  modelStatus: 'RESPONDED' | 'UNAVAILABLE' | 'FAILED' | string
  warnings: string[]
  dispatchedAgentIds?: number[]
  planStatus?: string
}

export interface EnvironmentReconstructionStatus {
  stage: string
  accepted: boolean
  reason: string
  manifestSha256: string | null
  reverseAgentIds: number[]
  postReconstructionModelPlanStatus?: 'PENDING' | 'PROPOSED' | 'READY' | string
  postReconstructionModelPlanAgentIds?: number[]
  postReconstructionModelPlanBoundToCurrentManifest?: boolean
  proposedMessageId?: number | null
}

export const missionDialogueApi = {
  async plan(input: MissionPlanRequest): Promise<MissionPlanResponse> {
    return (await http.post<MissionPlanResponse>('/mission-dialogue/plan', input)).data
  },
  async listMessages(runId: number): Promise<RunConversationMessage[]> {
    return (await http.get<RunConversationMessage[]>(`/runs/${runId}/conversation/messages`)).data
  },
  async sendMessage(runId: number, content: string, autoApply: boolean, requestedAgentIds?: number[]): Promise<RunConversationResponse> {
    return (await http.post<RunConversationResponse>(`/runs/${runId}/conversation/messages`, {
      content,
      autoApply,
      ...(requestedAgentIds?.length ? { requestedAgentIds } : {})
    })).data
  },
  async addCustomAgent(runId: number, definitionId: number): Promise<AgentTaskExecution> {
    return (await http.post<AgentTaskExecution>(`/runs/${runId}/agents/custom`, { definitionId })).data
  },
  async importPrelaunchPlan(runId: number, planId: string): Promise<void> {
    await http.post(`/runs/${runId}/conversation/import-prelaunch`, { planId })
  },
  async getEnvironmentStatus(runId: number): Promise<EnvironmentReconstructionStatus> {
    return (await http.get<EnvironmentReconstructionStatus>(`/runs/${runId}/environment-reconstruction/status`)).data
  },
  async planNextAfterReconstruction(runId: number, autoApply: boolean): Promise<RunConversationResponse> {
    return (await http.post<RunConversationResponse>(`/runs/${runId}/conversation/plan-next`, { autoApply })).data
  },
  async acceptReconstructionPlan(runId: number, messageId: number): Promise<unknown> {
    return (await http.post(`/runs/${runId}/conversation/plan-next/accept`, { messageId })).data
  }
}

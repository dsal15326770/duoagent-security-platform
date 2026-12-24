import { http } from '@/api/client'

export interface CustomAgentDefinition {
  id: number
  agentId: number
  code: string
  name: string
  team: string
  role: string
  phase: string
  instructions: string
  knowledgePath: string | null
  dependsOnIds: number[]
  outputFile: string
  enabled: boolean
  createdAt: string
  updatedAt: string
}

export type CustomAgentInput = Pick<CustomAgentDefinition,
  'name' | 'team' | 'role' | 'phase' | 'instructions' | 'knowledgePath' | 'dependsOnIds' | 'enabled'>

export const customAgentsApi = {
  async list(): Promise<CustomAgentDefinition[]> {
    return (await http.get<CustomAgentDefinition[]>('/custom-agents')).data
  },
  async create(input: CustomAgentInput): Promise<CustomAgentDefinition> {
    return (await http.post<CustomAgentDefinition>('/custom-agents', input)).data
  },
  async update(id: number, input: CustomAgentInput): Promise<CustomAgentDefinition> {
    return (await http.put<CustomAgentDefinition>(`/custom-agents/${id}`, input)).data
  },
  async remove(id: number): Promise<void> {
    await http.delete(`/custom-agents/${id}`)
  }
}

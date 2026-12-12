import axios from 'axios'
import { OpenAPI } from '@/api/core/OpenAPI'

type AiResponse = { code: number; msg: string; data: boolean }
const conversationPath = () => `${OpenAPI.BASE.replace(/\/$/, '')}/ai/conversation`

/** SSE 是 GET 流式响应，直接由 EventSource 管理，而不是普通 JSON POST。 */
export function getAiStreamUrl(path = conversationPath()) {
  return `${path}/connect`
}

export async function sendAiQuestion(content: string, path = conversationPath()) {
  const response = await axios.post<AiResponse>(
    `${path}/send-question`,
    [{ content, role: 'user' }]
  )
  return response.data
}

export async function generateDailyReconciliation(path = conversationPath()) {
  const response = await axios.post<AiResponse>(
    `${path}/daily-reconciliation`
  )
  return response.data
}

export async function disconnectRailStream(path: string) {
  await axios.post(path + '/un-connect')
}

import { chatApi } from '@/api'
import { useToast } from '@/composables/useToast'

const toast = useToast()

/**
 * 提交一次工具审批决定。
 *
 * 失败时不把状态留在 SUBMITTING，否则按钮会永久失效；回到 PENDING 让用户可以重试。
 */
export async function submitApproval(message, approved) {
  const approval = message?.approval
  if (!approval || !approval.approvalId || approval.status === 'SUBMITTING') {
    return
  }
  if (approval.status !== 'PENDING' && approval.status !== 'FAILED') {
    return
  }
  approval.status = 'SUBMITTING'
  try {
    await chatApi.decideApproval(approval.approvalId, approved)
    approval.status = approved ? 'APPROVED' : 'REJECTED'
  } catch (error) {
    approval.status = 'FAILED'
    approval.errorMessage = error?.message || '提交失败，请重试'
  }
}

export async function copyMessage(content) {
  try {
    await navigator.clipboard.writeText(content)
    toast.success('已复制到剪贴板')
  } catch (error) {
    toast.error(error?.message || '复制失败，请手动选择文本')
  }
}
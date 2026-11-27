import axios from './index'
import type { ReactionResponseDTO, Result, UserArticleDTO } from '@/types'

/**
 * 幂等地设置点赞状态。
 * liked=true → POST（确保已赞）；liked=false → DELETE（确保未赞）。
 * 重复调用结果一致，不再有「连点两次等于没点」的翻转问题。
 */
export async function setReaction(articleId: string, liked: boolean): Promise<Result<ReactionResponseDTO>> {
  const url = `/v1/articles/${articleId}/reaction`
  const response = liked ? await axios.post(url) : await axios.delete(url)
  return response.data
}

export async function getReactionStatus(articleId: string): Promise<Result<ReactionResponseDTO>> {
  const response = await axios.get(`/v1/articles/${articleId}/reaction`)
  return response.data
}

export async function getUserReactions(userId: string): Promise<Result<UserArticleDTO[]>> {
  const response = await axios.get(`/v1/reactions/user/${userId}`)
  return response.data
}

export async function countUserReactions(userId: string): Promise<Result<number>> {
  const response = await axios.get(`/v1/reactions/user/${userId}/count`)
  return response.data
}

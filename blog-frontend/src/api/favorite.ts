import axios from './index'
import type { FavoriteResponseDTO, Result, UserArticleDTO } from '@/types'

/**
 * 幂等地设置收藏状态。
 * favorited=true → POST（确保已收藏）；favorited=false → DELETE（确保未收藏）。
 */
export async function setFavorite(articleId: string, favorited: boolean): Promise<Result<FavoriteResponseDTO>> {
  const url = `/v1/articles/${articleId}/favorite`
  const response = favorited ? await axios.post(url) : await axios.delete(url)
  return response.data
}

export async function getFavoriteStatus(articleId: string): Promise<Result<FavoriteResponseDTO>> {
  const response = await axios.get(`/v1/articles/${articleId}/favorite`)
  return response.data
}

export async function getUserFavorites(userId: string): Promise<Result<UserArticleDTO[]>> {
  const response = await axios.get(`/v1/favorites/user/${userId}`)
  return response.data
}

export async function countUserFavorites(userId: string): Promise<Result<number>> {
  const response = await axios.get(`/v1/favorites/user/${userId}/count`)
  return response.data
}

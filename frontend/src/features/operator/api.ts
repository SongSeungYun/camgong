import { post } from '../../shared/api/client'

// 015 운영 API(contracts/operator-api.md). 모두 204
export const removeGroupBuy = (id: number) => post(`/api/operator/groupbuys/${id}/remove`)
export const blockOrganizer = (id: number) => post(`/api/operator/groupbuys/${id}/organizer/block`)
export const unblockOrganizer = (id: number) => post(`/api/operator/groupbuys/${id}/organizer/unblock`)
export const unblockMember = (email: string) => post('/api/operator/members/unblock', { email })

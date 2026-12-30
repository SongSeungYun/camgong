import { get, post, put } from '../../shared/api/client'
import type { GroupBuyCard, Page } from '../../shared/api/types'
import type { GroupBuyRequest } from './form/fieldMap'
import type { ListParams } from './list/listParams'

export function fetchGroupBuys(p: ListParams, cursor?: string): Promise<Page<GroupBuyCard>> {
  const sp = new URLSearchParams({ status: p.status, sort: p.sort })
  if (p.category) sp.set('category', p.category)
  if (p.q) sp.set('q', p.q)
  if (p.school) sp.set('school', p.school)
  if (cursor) sp.set('cursor', cursor)
  return get(`/api/groupbuys?${sp}`)
}

/** 009 비로그인 학교 검색 후보 */
/** name은 학교 이름 목록에 없는 키면 null(018) */
export interface SchoolItem { school: string; name: string | null }
export const fetchSchools = (q: string) => get<{ items: SchoolItem[] }>(`/api/schools?${new URLSearchParams({ q })}`)

export const createGroupBuy = (b: GroupBuyRequest) => post<{ id: number }>('/api/groupbuys', b)
export const updateGroupBuy = (id: number, b: GroupBuyRequest) => put<{ id: number }>(`/api/groupbuys/${id}`, b)
export const cancelGroupBuy = (id: number) => post(`/api/groupbuys/${id}/cancel`)

export type MyRole = 'organizer' | 'participant'

export function fetchMyGroupBuys(role: MyRole, cursor?: string): Promise<Page<GroupBuyCard>> {
  const sp = new URLSearchParams({ role })
  if (cursor) sp.set('cursor', cursor)
  return get(`/api/me/groupbuys?${sp}`)
}

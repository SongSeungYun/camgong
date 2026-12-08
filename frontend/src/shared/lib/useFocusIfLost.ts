import { useEffect, type RefObject } from 'react'

/**
 * deps가 바뀐 뒤 포커스가 body로 빠져 있으면(누른 버튼이 다시 그려지며 사라짐) ref로 옮긴다.
 * when이 false면 아무것도 하지 않는다: 처음 그릴 때나 사용자가 아무것도 안 했을 때 포커스를 뺏지 않는다.
 */
export function useFocusIfLost(ref: RefObject<HTMLElement | null>, when: boolean, deps: unknown[]) {
  useEffect(() => {
    if (!when) return
    const a = document.activeElement
    // main은 ConfirmDialog가 연 버튼을 못 찾을 때 보내는 곳이라 잃은 것으로 본다
    if (!a || a === document.body || a.tagName === 'MAIN' || !document.contains(a)) ref.current?.focus()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, deps)
}

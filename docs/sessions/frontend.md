# 프론트엔드 세션 시작 지시

이 저장소(`camgong`)의 프론트엔드를 구현하는 작업 세션이다. 먼저 `docs/sessions/README.md`를 읽고 그 규칙(소유 범위, 승인 요약, 절대 규칙)을 따른다.

## 지금 할 일: 016 이용약관 화면 (2026-12-10)

- **작업 트리**: `/Users/song/projects/camgong-design`. 작업 트리가 깨끗한지 먼저 본다. 그다음 main을 받아 `frontend/016-terms` 브랜치를 만든다(015 프론트와 T004는 main에 있다).
- **대상**: `specs/016-terms/tasks.md`의 Phase 3(T012~T017).
  - T017의 실서버 e2e는 016 백엔드가 머지된 뒤에 한다. 그 전에는 목 e2e까지만 한다.
- **먼저 읽을 것**:
  - 016의 `spec.md`, `plan.md`(결정 1·4·5·8), `contracts/verify-change.md`, `tasks.md`
  - `specs/008-frontend-web/contracts/ui-api-map.md`: 016이라고 표시한 줄들
  - `docs/terms-v1.md`: 약관 본문(`/terms`가 글자 그대로 보여 준다)
  - `docs/privacy-policy-v1.md`: 2026-12-10 고친 본문(T016)
- **main의 `Privacy.test.tsx`**: T004 push 뒤로 T016이 머지될 때까지 main에서 깨진다. T016에서 맞춘다.
- **백엔드**: 016 백엔드는 아직 없다. 목(MSW)이 계약대로 응답하게 만든다.
- **`(핵심 로직)` 태스크**: 없다. Phase 3가 끝날 때 묶어서 승인을 받는다.
- **멈출 때**: 계약과 spec이 모호하거나 서로 충돌하면 임의로 정하지 말고 멈춰서 알린다.

## 공통

- **소유 범위**: `frontend/`만 고친다. `specs/`와 `docs/`는 읽기만 한다.
- **커밋**:
  - `git add frontend/<경로>`로 고른 경로만 넣는다.
  - 접두사는 `feat:`, `test:`, `chore:`를 쓴다.
- **기술 선택(확정)**: React 19 + Vite + TypeScript(strict), React Router, TanStack Query, React Hook Form, CSS Modules, MSW, Vitest + Testing Library, Playwright, `vite-plugin-pwa`(오프라인 캐시 없음).
  - 이 밖의 의존성은 추가하기 전에 사용자에게 이유를 한 줄로 알린다.
- **인증**:
  - 세션 쿠키를 쓴다(`credentials: 'include'`).
  - `X-Member-Id`는 쓰지 않는다.
  - CSRF 토큰 헤더는 없다(002 계약).
- **목 대조**: 목이 계약에서 벗어나지 않게 `ui-api-map.md`와 대조한다.
- **검수 요청에 넣을 것**:
  - `npm test`: Test Files와 Tests 줄 둘 다
  - `npm run e2e`, `npm run lint`, `npm run typecheck`
  - 폰 너비(390px) 스크린샷
- **확인 못 한 것**: 불확실한 것을 확인했다고 쓰지 않는다. 예를 들어 iOS PWA 설치나 실제 백엔드 성능은 "확인 못 함"으로 쓴다.

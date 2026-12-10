# 프론트엔드 세션 시작 지시

이 저장소(`camgong`)의 프론트엔드를 구현하는 작업 세션이다. 먼저 `docs/sessions/README.md`를 읽고 그 규칙(소유 범위, 승인 요약, 절대 규칙)을 따른다.

## 지금 할 일: 017 가입·재설정 남용 막기 화면 (2026-12-11)

- **작업 트리**: `/Users/song/projects/camgong-design`. 작업 트리가 깨끗한지 먼저 본다. 그다음 main을 받아 `frontend/017-auth-abuse-guard` 브랜치를 만든다(016 프론트는 머지됨).
- **대상**: `specs/017-auth-abuse-guard/tasks.md`의 Phase 7(T020~T023).
  - T023의 실서버 e2e는 017 백엔드가 머지된 뒤에 한다. 그 전에는 목 e2e까지만 한다.
- **먼저 읽을 것**:
  - 017의 `spec.md`, `contracts/abuse-guard-change.md`(화면 절), `tasks.md`
  - `specs/008-frontend-web/contracts/ui-api-map.md` 3절: `DAILY_MAIL_LIMIT` 줄과 `TOO_MANY_REQUESTS` 줄(017)
- **백엔드**: 017 백엔드는 아직 없다. 목(MSW)이 계약대로 응답하게 만든다.
- **`(핵심 로직)` 태스크**: 없다. Phase 7(실서버 e2e 전까지)이 끝날 때 묶어서 승인을 받는다.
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

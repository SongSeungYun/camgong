# 프론트엔드 세션 시작 지시

이 저장소(`camgong`)의 프론트엔드를 구현하는 작업 세션이다. 먼저 `docs/sessions/README.md`를 읽고 그 규칙(소유 범위, 승인 요약, 절대 규칙)을 따른다.

## 지금 할 일: 015 운영자 기능 화면 (2026-12-07)

- **작업 트리**: `/Users/song/projects/camgong-design`. 작업 트리가 깨끗한지 먼저 본다. 그다음 main을 받아 `frontend/015-operator-actions` 브랜치를 만든다.
- **대상**: `specs/015-operator-actions/tasks.md`의 Phase 5(T018~T023).
  - 관제탑 문서(T024~T027)는 이미 끝났으므로 T022도 바로 해도 된다.
  - T023의 실서버 e2e는 백엔드가 머지된 뒤에 한다. 그 전에는 목 e2e까지만 한다.
- **먼저 읽을 것**:
  - 015의 `spec.md`, `plan.md`(결정 3·5·8·9), `contracts/operator-api.md`, `tasks.md`
  - `specs/008-frontend-web/contracts/ui-api-map.md`: 015라고 표시한 줄들
  - `docs/design-v2.md`: 카드, 확인 대화상자, 색 대비 규칙
  - `docs/privacy-policy-v1.md`, `docs/consent-v1.md`: 고친 본문
- **백엔드**: 아직 없다. 목(MSW)이 계약대로 응답하게 만든다.
- **화면 위치**: 운영자 화면은 상세의 하단 바가 아니라 맨 아래 카드에 둔다(plan 결정 8).
- **보호책임자 메일 주소**: 처리방침 화면, 로그인 막힘 안내, 내림 알림이 같은 값을 쓴다. 한 곳에서 가져오게 한다.
- **`(핵심 로직)` 태스크**: 없다. 단계가 끝날 때 묶어서 승인을 받는다.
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

# Specification Quality Checklist: 이용약관 (짧은 약관, 가입 때 동의)

**Purpose**: Validate specification completeness and quality before proceeding to planning
**Created**: 2026-12-09
**Feature**: [spec.md](../spec.md)

## Content Quality

- [x] No implementation details (languages, frameworks, APIs)
- [x] Focused on user value and business needs
- [x] Written for non-technical stakeholders
- [x] All mandatory sections completed

## Requirement Completeness

- [x] No [NEEDS CLARIFICATION] markers remain
- [x] Requirements are testable and unambiguous
- [x] Success criteria are measurable
- [x] Success criteria are technology-agnostic (no implementation details)
- [x] All acceptance scenarios are defined
- [x] Edge cases are identified
- [x] Scope is clearly bounded
- [x] Dependencies and assumptions identified

## Feature Readiness

- [x] All functional requirements have clear acceptance criteria
- [x] User scenarios cover primary flows
- [x] Feature meets measurable outcomes defined in Success Criteria
- [x] No implementation details leak into specification

## Notes

- 사용자 결정 2개를 반영했다(2026-12-09, 둘 다 추천안).
  - FR-007·FR-008: 약관 동의를 따로 받고 버전과 시각을 기록한다.
  - FR-003: 금지 글은 기본 목록이다.
- 기본값 6개는 사용자에게 알렸고 반대가 없었다. Clarifications와 Assumptions에 적었다.
- 약관 본문의 내용(FR-002~FR-006)은 화면 동작이 아니라 문서 내용이다. 그래서 FR-002~FR-006의 확인 방법은 US2 Independent Test에서 "약관에 항목이 있는지 본다"로 정했다.
- "서버", "배포"는 015·002 스펙과 같은 수준의 용어로 보고 구현 세부로 치지 않았다.

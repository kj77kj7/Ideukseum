# 이득셈 · 맞춤형 금융혜택 통합 추천 서비스 (로컬 테스트 서버)

캡스톤디자인 프로젝트의 로컬 테스트용 Spring Boot 서버와 웹 UI.

## 실행

1. Java 17 이상
2. Ollama 실행 + 임베딩 모델 `ollama pull bge-m3`
3. 로컬 PostgreSQL(pgvector) 켜기: `db-start.cmd` (끄기 `db-stop.cmd`)
   - 설치 위치: `C:\Users\JangKyoungJun\pgsql` (PostgreSQL 17.12 + pgvector 0.8.1), 데이터: `C:\Users\JangKyoungJun\pgsql-data`
   - 계정: `postgres` / `postgres`, 포트 5432 (수업 설정과 같음)
4. API 키: `src/main/resources/application-secret.properties` (Groq · 공공데이터포털 · 온통청년 · 금융상품한눈에)
   - 서버가 켜질 때 공공 API 4종을 호출한다. 인터넷이 없거나 실패하면 카탈로그 기본값으로 계산한다
5. IntelliJ에서 `BenefitApplication` 실행 → http://localhost:8080

| 주소 | 화면 |
|---|---|
| `/` | AI 상담 (챗봇) |
| `/calculator.html` | 빠른 계산기 (폼 입력) |

### 실행 프로필

| 프로필 | 내용 |
|---|---|
| (기본) | Groq 채팅 + 로컬 PostgreSQL(pgvector). 안내문 · 자주 묻는 질문이 DB에 남아 다시 켜도 바로 준비된다 |
| `memory` | DB 없이 실행. 안내문은 메모리 저장소(켤 때마다 약 30초 임베딩), 자주 묻는 질문은 키워드 규칙으로 대신 |
| `school` | 학교 PostgreSQL(10.70.41.50). 학교 네트워크에서만 |
| `local` | 채팅도 로컬 Ollama(qwen2.5:3b). CPU에서 자유 질문 답변 20~40초 |
| `claude` | 채팅을 Claude(claude-sonnet-4-6)로. Groq 무료 요금의 분당 토큰 제한 없이 연달아 질문 가능. 키는 `spring.ai.anthropic.api-key` |

예) DB 없이 로컬 AI만으로: `--spring.profiles.active=memory,local`

## AI 기능 (수업 주차별 적용)

| 주차 | 수업 기능 | 프로젝트에서 하는 일 | 위치 |
|---|---|---|---|
| 9/09 | Groq 연결 + ChatClient 기본 호출 | 챗봇 답변 · 조건 추출 | `application.properties` |
| 9/16 | 역할 시스템 프롬프트 + 요청 옵션 + **스트리밍** `Flux<String>` | 상세 패널 "AI 쉬운 설명" | `ai/ExplainService`, `POST /ai/explain-stream` |
| 9/23 | PromptTemplate · SystemPromptTemplate, 로컬 Ollama | 시스템 프롬프트 변수 채우기, 추출 지시문, `local` 프로필 | `BenefitContextAdvisor`, `LlmSlotExtractor` |
| 9/30 | 예시 기반 JSON + `.entity()`, **ListOutputConverter** | "스물아홉, 연봉 이천팔백" 조건 추출 / 신청 전 체크리스트 | `LlmSlotExtractor`, `ai/ChecklistService` |
| 10/07 | bge-m3 임베딩 + VectorStore + SearchRequest(topK · 유사도 · 필터) | 제도 안내문 검색, 검색 결과 확인 | `rag/RagService`, `POST /rag/search` |
| 10/28 | 임베딩 + pgvector SQL(`<=>`) + 거리 기준 판정 (얼굴 검색), WebClient | **자주 묻는 질문 의미 매칭** (예시 질문 등록 · 가장 가까운 질문 찾기) / **공공 API 호출** | `faq/FaqService`, `POST /faq/add` · `/faq/find`, `data/PublicDataClient` |
| 11/04 | 직접 만든 Advisor, **SafeGuardAdvisor** | 대화 상황 주입 / 투자 · 대출 권유 차단 | `BenefitContextAdvisor`, `ChatConfig` |
| 11/11 | Chat Memory, **MaskAdvisor** | 이어지는 대화 / 개인정보 가림 (입력에도 같은 규칙) | `ChatConfig`, `chat/advisor/MaskAdvisor` |
| 11/18 | ETL(TextReader → TokenTextSplitter → add), **QuestionAnswerAdvisor**, chatMemory.add | 안내문 적재 · 업로드 / 질문에 맞는 안내문 붙이기 / 서버 답변을 기억에 남기기 | `RagService.etl`, `POST /rag/etl`, `ChatConfig` |
| 11/25 | **Tool Calling** (`@Tool` · `@ToolParam` · `.tools()`) | 오늘 날짜 확인(신청 기간 질문) / "연봉이 오르면?" 가정 계산을 계산 엔진으로 | `chat/tool/DateTimeTools`, `chat/tool/BenefitTools`, `ChatController.llm` |

## 구조

```
model/     UserProfile(입력 5개) · Product(정규화된 제도 사양) · Evaluation(비교표 한 행)
service/   ProductCatalog · BenefitCalculator · RecommendService (계산 엔진)
chat/
  ChatConfig          ChatClient: MaskAdvisor → SafeGuardAdvisor → BenefitContextAdvisor → 대화 메모리 → QuestionAnswerAdvisor
  ChatController      답변 경로 결정, SSE, 대화 초기화, 상태 확인
  ChatContext         서버가 만드는 답변(계산 결과 · 빠진 조건 · 제도별 답변 · 의도별 답변)
  SlotExtractor       정규식 조건 추출 / LlmSlotExtractor: 놓친 조건을 LLM으로 보강
  ConversationStore   대화별 조건 · 계산 결과 · 이야기 중인 제도
  advisor/            MaskAdvisor · BenefitContextAdvisor
  tool/               DateTimeTools(오늘 날짜) · BenefitTools(가정 계산)  ← Tool Calling
ai/        AiController(/ai) · ExplainService(스트리밍 설명) · ChecklistService(체크리스트)
faq/       FaqController(/faq) · FaqService(자주 묻는 질문 의미 매칭)
rag/       RagController(/rag) · RagService(ETL · 검색) · VectorStoreConfig(memory 프로필 저장소)
data/      PublicDataClient(공공 API 호출, WebClient) · PublicDataService(시작 시 수집) · OfficialInfo(공식 안내 한 건)
resources/ prompts/system.md · prompts/rag.st · docs/*.md(제도 안내문, 공식 안내 기준 직접 작성) · schema.sql(FAQ 테이블)
```

### 챗봇 흐름

판단은 코드가, 말은 AI가 한다.

```
사용자 메시지 (개인정보는 MaskAdvisor 규칙으로 먼저 가림)
  → 조건 추출 → 나이 · 연소득 · 고용형태 · 월 저축여력이 모이면 계산 엔진이 바로 계산 (쓸 시점은 선택)
  → 계산 결과 · 빠진 조건 안내도 사용자가 바란 기준에 맞춰 AI가 답변 (금액은 계산 엔진 값만 사용)
  → 답변 경로
     1. 왜 빠졌는지 / 두 제도 중복 가입 → 서버가 정해진 문장으로
        (계산 결과 · 빠진 조건은 3번 AI 경로로 답하고, AI 호출이 실패하면 서버 요약 문장으로 대신함)
     2. 자주 묻는 질문 (제도 목록 · 사용법 · 개인정보 · 인사 · 확인된 중복 제한) → FaqService가 의도를 찾아 정해진 문장으로
     3. 그 밖의 자유 질문 · 가정 질문("만약 연봉이 오르면?") → ChatClient.call() (Groq) + 도구(날짜 · 가정 계산)
          MaskAdvisor → SafeGuardAdvisor → BenefitContextAdvisor(현재 상황) → 대화 메모리 → QuestionAnswerAdvisor(안내문)
          제도 이름 없이 이어지는 질문은 직전에 이야기한 제도의 안내문에서 찾는다
```

## API

| 메서드 | 경로 | 설명 |
|---|---|---|
| POST | `/api/chat/stream` | `{conversationId, message}` → SSE. `data:{type: notice\|draft\|result\|sources\|token\|done\|error}` |
| GET | `/api/chat/{id}/result` | 대화의 마지막 계산 결과 |
| DELETE | `/api/chat/{id}` | 대화 메모리 · 결과 초기화 |
| GET | `/api/ai/status` | 채팅 모델 · Ollama · 안내문 · FAQ 상태 |
| POST | `/ai/explain-stream` | 조건 5개 + `productId`, `bundle` → 쉬운 설명 (text 스트림) |
| POST | `/ai/checklist` | `productId` → 신청 전 체크리스트 (`List<String>`) |
| POST | `/rag/etl` | `file`(.txt · .md), `productId`(선택) → 문서를 추출-변환-적재 |
| POST | `/rag/search` | `question`, `productId`(선택) → 검색된 조각 · 유사도 |
| POST | `/faq/add` | `question`, `intent` → 예시 질문 등록 (비슷한 질문이 있으면 거부) |
| POST | `/faq/find` | `question` → 가장 가까운 예시 질문 · 의도 · 거리 |
| POST | `/api/recommend` | 조건 5개 → 비교표 · 추천 조합 · 제외 사유 |
| GET | `/api/products` · `/api/employment-types` · `/api/meta` | 카탈로그 · 고용형태 · 데이터 수집 현황 (API별 성공 여부) |
| GET | `/api/official/{productId}` | 공공 API에서 받은 제도 공식 안내 원문 |

## 계산식

정부 지원금 = 월 지원액 × 지원 개월 수 (근로장려금은 국세청 단독가구 산정식)

- 월 지원액: 공식 안내의 정부기여금 비율(청년미래적금 6%) · 정액 매칭(청년내일저축계좌 월 30만원, 희망저축계좌 Ⅱ 연차별 10→20→30만원) · 수당(청년월세 월 최대 20만원, 구직촉진수당 월 60만원~)
- 가구 소득 기준은 1인 가구로 보고 2026년 기준중위소득(1인 월 2,564,238원)을 연소득으로 바꿔 판단 (50% 1,538만원 · 60% 1,846만원 · 120% 3,692만원 · 200% 6,154만원)
- 추천 조합: 정부 지원금이 큰 순서로 담고, 적금형은 남은 월 저축여력 안에서 다시 계산
- 공식 안내에 숫자가 없는 값은 계산 항목에서 뺐다: 정책 적금의 은행 기본금리 · 중도해지 금리, 만기 유지 확률, 신청 소요 시간, 공식 확인되지 않은 중복 가입 제한
- 금리만 공시된 청년주택드림청약통장은 금액 대신 혜택 문장(최대 연 4.5% · 소득공제 · 대출 연계)으로 보여 준다

## 챗봇의 정보 부족 안내

1. 공식 안내(kind=official)나 제도 안내문에 있으면 그대로 답한다.
2. 없고 변경 전 정보(kind=previous, 예: 청년미래적금 이전의 청년도약계좌)에만 있으면, 바뀌기 전 정보라 정확하지 않을 수 있다고 먼저 밝히고 답한다.
3. 둘 다 없으면 확인된 정보가 없다고 답하고 운영기관을 안내한다.

## 데이터 출처

| 데이터 | API | 쓰는 곳 |
|---|---|---|
| 은행 적금 12개월 기본금리 | 금융감독원 금융상품한눈에 | 참고 금리 표시 (계산에는 쓰지 않음) |
| 청년월세 · 국민취업지원제도 · 근로장려금 | 행정안전부 공공서비스(혜택) 정보 (공공데이터포털) | 공식 안내 원문 → RAG · 상세 화면 링크 |
| 청년내일저축계좌 · 희망저축계좌 Ⅱ | 한국사회보장정보원 중앙부처 복지서비스 (공공데이터포털) | 〃 |
| 청년미래적금 · 청년주택드림청약통장 | 온통청년 청년정책 | 〃 |
| 청년도약계좌 (청년미래적금의 이전 제도) | 온통청년 청년정책 | 변경 전 정보 → RAG |
| 2026년 기준중위소득 | 보건복지부 고시 | 가구 소득 기준 환산 |

- 나이 · 소득 기준, 지원금, 납입 한도는 위 공식 안내(2026.12 확인)를 보고 `ProductCatalog`에 숫자로 옮겨 적었다.
  청년도약계좌는 2025.12.31 신규 가입이 중단되어 청년미래적금으로 바꿨다.

## 교체 예정

- 가구원 수 입력 → 가구 소득 기준을 가구원 수별 기준중위소득으로 판단
- 수집 주기 → 서버 시작 시 1회에서 정기 수집(@Scheduled)으로

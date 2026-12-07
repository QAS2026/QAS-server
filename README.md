# QAS Server

웹사이트 또는 GitHub 저장소를 대상으로 AI QA를 제공할 서비스의 Spring Boot 백엔드입니다. 현재는 GitHub 로그인·로그아웃, MySQL 회원 정보 저장, GitHub App 설치 검증, 회원별 설치·저장소 목록 저장 및 마지막 선택 복원을 제공합니다.

## 실행 환경

- Java 25
- Spring Boot 4.1.1
- Gradle 9.8.1 Wrapper
- MySQL

## 로컬 실행

IntelliJ에서 프로젝트 루트를 열고 Project SDK / Gradle JVM을 JDK 25로 설정합니다. 실행 구성의 Working directory는 프로젝트 루트로 지정합니다.

Docker Desktop을 실행한 뒤 서버 저장소 루트에서 MySQL을 시작합니다.

```sh
cp -n .env.example .env
# .env의 MYSQL_PASSWORD와 MYSQL_ROOT_PASSWORD를 로컬 비밀번호로 바꿉니다.
docker compose up -d --wait mysql
```

MySQL은 `qas` 데이터베이스와 애플리케이션 전용 사용자 `qas`를 생성합니다. `.env`의 `MYSQL_PASSWORD`와 아래 `spring.datasource.password`를 같은 값으로 설정합니다. 3306 포트를 이미 사용 중이면 `.env`의 `MYSQL_PORT`와 JDBC URL의 포트를 함께 바꿉니다.

애플리케이션 첫 실행 시 Hibernate가 `members`, `member_github_catalogs`, `member_github_installations`, `member_github_repositories` 테이블을 생성합니다. 기존 DB에도 `ddl-auto=update`로 새 테이블이 추가됩니다. MySQL 데이터는 Docker 볼륨에 남으므로 컨테이너를 다시 만들어도 유지됩니다.

`config/local.properties.example`을 `config/local.properties`로 복사한 뒤 MySQL 접속 정보와 GitHub App 값을 채웁니다. 실제 설정 파일은 Git에서 제외합니다.

```properties
app.github.client-id=YOUR_CLIENT_ID
app.github.client-secret=YOUR_CLIENT_SECRET
app.github.app-id=YOUR_NUMERIC_APP_ID
app.github.slug=your-app-slug
app.frontend.base-url=http://localhost:3000
spring.datasource.url=jdbc:mysql://localhost:3306/qas?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true
spring.datasource.username=qas
spring.datasource.password=YOUR_DATABASE_PASSWORD
```

환경 변수로 설정할 수도 있습니다.

| 환경 변수 | 용도 | 기본값 |
| --- | --- | --- |
| `GITHUB_CLIENT_ID` | GitHub App의 Client ID | 없음 |
| `GITHUB_CLIENT_SECRET` | GitHub App의 Client secret | 없음 |
| `GITHUB_APP_ID` | 숫자 App ID | 없음 |
| `GITHUB_APP_SLUG` | GitHub App 페이지 URL의 마지막 이름 | 없음 |
| `FRONTEND_BASE_URL` | 로그인·설치 이후 이동할 프론트엔드 origin, CORS 허용 origin | `http://localhost:3000` |
| `DB_URL` | MySQL JDBC URL | `jdbc:mysql://localhost:3306/qas` (연결 시간대 UTC) |
| `DB_USERNAME` | MySQL 사용자 | `qas` |
| `DB_PASSWORD` | MySQL 비밀번호 | 빈 문자열 |
| `JPA_DDL_AUTO` | Hibernate 스키마 관리 방식 | `update` |
| `PORT` | 서버 포트 | `8080` |
| `COOKIE_SECURE` | HTTPS용 세션 쿠키 설정 | `false` |

설정 파일과 환경 변수 중 한 방식을 선택하세요. 로컬 properties가 기본 application.yaml보다 우선합니다. `FRONTEND_BASE_URL`은 실제 클라이언트 주소에 맞춰 변경하며, 경로·쿼리 없이 scheme/host/port만 지정합니다.

```sh
./gradlew bootRun
```

진입점은 `com.qas.server.QasServerApplication`입니다. 실행에는 MySQL 연결이 필요합니다. GitHub App 설정이 빠진 상태에서 로그인을 시도하면 프론트엔드에 로그인 불가 안내가 표시됩니다.

QA Studio 화면은 [QAS-client](https://github.com/QAS2026/QAS-client)에서 실행합니다. 로컬 기본값은 클라이언트 `http://localhost:3000`과 서버 `http://localhost:8080`입니다. 클라이언트 포트를 변경하면 서버의 `FRONTEND_BASE_URL`도 같은 origin으로 설정합니다. 이 값은 CORS와 로그인·설치 완료 후 돌아갈 주소에 적용됩니다.

## GitHub App 등록

[GitHub App 등록 페이지](https://github.com/settings/apps/new)에서 다음과 같이 설정합니다.

| 항목 | 로컬 설정 |
| --- | --- |
| Homepage URL | 실제 프론트엔드 주소 |
| Callback / Redirect URI | `http://localhost:8080/login/oauth2/code/github` |
| Setup URL | `http://localhost:8080/api/github/installations/callback` |
| Request user authorization (OAuth) during installation | 체크 해제: 로그인 후 설치하는 별도 흐름 |
| Expire user authorization tokens | 체크 유지 |
| Redirect on update | 체크 해제: 화면에서 설치 정보 새로고침 API 호출 |
| Webhook → Active | 체크 해제: 현재 웹훅 미구현 |
| Repository permissions → Metadata | Read-only |
| Contents 및 나머지 권한 | 현재 목록 조회에는 추가 권한 불필요. 향후 코드 QA에 Contents Read-only 필요 |

Client ID와 App ID는 서로 다른 값입니다. 현재는 사용자 토큰으로 설치와 저장소를 조회하므로 App private key는 필요하지 않습니다. [GitHub 사용자 토큰 문서](https://docs.github.com/en/apps/creating-github-apps/authenticating-with-a-github-app/generating-a-user-access-token-for-a-github-app)

## API와 프론트엔드 연결

| 메서드 | 경로 | 기능 |
| --- | --- | --- |
| GET | `/api/csrf` | CSRF token / headerName |
| GET | `/api/auth/login` | GitHub 로그인 시작 |
| GET | `/login/oauth2/code/github` | Spring Security OAuth 콜백 |
| GET | `/api/me` | 저장된 사용자 공개 프로필과 내부 회원 ID `memberId` |
| POST | `/api/auth/logout` | 세션 폐기, 성공 시 204 |
| GET | `/api/github/installations` | 회원별로 저장된 설치 목록. 최초 조회 시 GitHub와 동기화 |
| POST | `/api/github/installations/refresh` | GitHub에서 설치·저장소 전체 목록을 갱신하고 설치 목록 반환 |
| GET | `/api/github/installations/selection` | 마지막으로 선택한 `installationId`, `repositoryId` 반환 |
| POST | `/api/github/installations/selection` | 해당 회원의 저장된 목록에서 설치·저장소를 검증하고 마지막 선택 저장 |
| POST | `/api/github/installations/start` | 설치 URL 발급 (`url` 필드) |
| GET | `/api/github/installations/callback` | state 및 설치 접근 권한 검증 |
| GET | `/api/github/installations/{id}/repositories?page=1` | 해당 회원의 DB에 저장된 저장소 조회, 이름·ID 순서로 30개씩 |

프론트엔드 연결 시 다음을 적용합니다.

1. 로그인은 브라우저를 서버의 `/api/auth/login`으로 이동시켜 시작합니다.
2. API 요청에는 `credentials: 'include'`를 사용합니다. 허용 origin은 `FRONTEND_BASE_URL` 하나입니다.
3. POST 전 `/api/csrf`를 호출하고 응답의 `headerName`에 `token`을 넣습니다. 로그인·로그아웃 이후에는 새 토큰을 받습니다.
4. 설치 API가 반환한 `url`로 브라우저를 이동합니다.
5. 로그인 성공 시 프론트엔드 `/`로, 실패 시 `/?authError=...`로 돌아옵니다.
6. 설치 완료 시 프론트엔드 `/?installation=...`로 돌아옵니다. 상태값은 `success`, `pending`, `invalid-state`, `failed`, `unverified`입니다.
7. 화면 진입 시 설치 목록과 `/api/github/installations/selection`을 조회하고, 저장된 선택이 있으면 해당 설치의 저장소 페이지를 표시합니다. 페이지당 30개이며, 페이지를 이동해도 GitHub API를 다시 호출하지 않습니다.
8. 사용자가 저장소를 선택하면 `/api/github/installations/selection`에 `{"installationId": 101, "repositoryId": 123}`를 POST합니다. 응답도 같은 형식입니다. 선택한 적이 없거나 선택한 저장소가 갱신 시 사라지면 두 필드는 `null`입니다.
9. 새로고침 버튼이나 GitHub 설정 변경 후에는 `/api/github/installations/refresh`에 POST하고 설치 목록과 마지막 선택을 다시 표시합니다. 모든 POST에는 CSRF 토큰이 필요합니다.

설치·저장소 목록의 첫 조회는 현재 앱의 활성 설치와 설치별 접근 가능한 저장소를 GitHub의 마지막 페이지까지 조회해 회원별로 저장합니다. 설치가 없는 빈 목록도 저장하므로 재진입할 때 반복 조회하지 않습니다. 설치 완료 콜백은 저장된 목록을 신뢰하지 않고 GitHub에서 새로 조회한 결과로 검증·동기화합니다.

갱신은 전체 조회가 성공한 뒤 하나의 DB 트랜잭션으로 반영합니다. GitHub 조회나 DB 저장이 실패하면 기존 목록과 선택을 유지합니다. 갱신 결과에 계속 포함된 선택은 유지하고, 삭제·접근 해제·설치 중지 등으로 사라진 선택은 초기화합니다. 같은 조직 설치라도 회원별로 접근 가능한 저장소가 다를 수 있어 목록과 선택은 회원별로 분리합니다.

저장된 목록은 화면 표시와 선택 복원용입니다. 현재 QA 실행 API는 없으며, 향후 실제 QA나 코드 접근을 구현할 때는 저장된 목록만으로 권한을 허용하지 않고 GitHub에서 최신 접근 권한을 확인해야 합니다.

로그인할 때 GitHub 계정 ID를 기준으로 `members`의 회원을 생성하거나 공개 프로필과 최근 로그인 시각을 갱신합니다. GitHub 닉네임을 바꿔도 내부 `memberId`는 유지됩니다. `/api/me`의 `id`는 GitHub 계정 ID입니다. 이메일과 OAuth 토큰은 회원 DB에 저장하지 않습니다.

`/api/me`는 인증이 없거나 해당 세션의 회원 정보가 없으면 401을 반환합니다. 회원 저장에 실패하면 로그인을 완료하지 않고 `authError=storage`로 이동합니다. OAuth 토큰은 브라우저에 전달하지 않으며, 로그인 오류 로그에는 고정된 오류 분류만 남깁니다.

회원 저장은 `saveGitHubMember()`의 `@Transactional`로 처리합니다. 최초 로그인 요청이 동시에 회원이 없다고 조회한 뒤 저장하면 GitHub ID의 고유 제약으로 한쪽이 실패할 수 있습니다. 실패한 요청은 재시도하지 않고 롤백한 뒤 `authError=storage`로 이동합니다. 기존 회원의 재로그인은 같은 회원 정보를 갱신합니다.

로컬에서는 서버와 클라이언트 모두 `localhost`를 사용하세요. `127.0.0.1`과 섞으면 세션 쿠키가 공유되지 않습니다. 배포 시 HTTPS와 `COOKIE_SECURE=true`를 사용합니다. 현재 SameSite=Lax 정책에서는 프론트와 서버가 같은 site에 있어야 합니다. 서로 다른 site에 배포하려면 쿠키 정책과 CSRF 구성을 별도로 검토해야 합니다.

## 코드 구조

```text
com.qas.server
  controller/   AuthController, CsrfController, GitHubInstallationController
  service/      GitHub 로그인, App 설치 확인, 회원 저장, 회원별 목록 동기화·선택 저장
  client/       GitHubApiClient
  entity/       Member, GitHubCatalog, GitHubInstallation, GitHubRepository
  repository/   회원·설치·저장소·선택의 JPA 저장소
  dto/          API 요청·응답 DTO
  exception/    GitHubIntegrationException, GlobalExceptionHandler
  config/       SecurityConfig, GitHubClientConfig, 인증 및 프론트엔드 설정
```

GitHub 최초 조회·새로고침·설치 완료 요청은 `Controller → GitHubInstallationService → GitHubApiClient → GitHub API` 순서로 조회한 뒤 `GitHubCatalogService → Repository`를 통해 저장합니다. 일반 목록 조회와 선택 저장은 DB를 사용합니다. OAuth 로그인에서 받은 프로필은 `GitHubOAuth2UserService → MemberService → MemberRepository`를 거쳐 MySQL에 저장합니다.

## 테스트

```sh
./gradlew build --no-daemon
```

기본 빌드는 테스트 전용 H2 DB를 사용합니다. 회원 생성·재로그인·동시 최초 가입 충돌 시 롤백 및 재시도 없는 실패·DB 장애 시 로그인 거부와 함께 목록의 전체 페이지 저장, 로그아웃 후 선택 복원, 회원별 접근 범위, 갱신 시 선택 유지·초기화, GitHub·DB 오류 시 이전 목록 보존, 설치 콜백의 최신 권한 확인을 검증합니다. 테스트에서 GitHub API는 대역을 사용합니다.

MySQL에서도 확인하려면 테스트 전용 데이터베이스를 준비하고 `TEST_DB_URL`, `TEST_DB_USERNAME`, `TEST_DB_PASSWORD`로 접속 정보를 지정합니다. 테스트는 회원 데이터를 초기화하므로 개발·운영 DB와 분리합니다.

## 현재 범위

다음 구현 범위는 웹훅, 앱 private key를 사용하는 백그라운드 작업, LLM QA 실행입니다. 회원별 설치·저장소 목록과 마지막 선택은 DB에 유지됩니다. 세션과 access/refresh token은 서버 메모리에 유지되며 재시작·로그아웃·세션 만료 시 다시 로그인해야 합니다.

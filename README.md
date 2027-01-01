# AICS Team Project Server

대학 수업에서 진행하는 팀 프로젝트를 관리하는 서비스의 백엔드입니다.
학생은 팀 구성부터 제안서 작성, 회의록과 산출물 제출, 상호평가까지 진행하고,
교수와 조교는 담당 분반의 진행 상황을 확인하고 피드백과 평가를 남깁니다.

## 주요 기능

- 강좌·분반 관리, 수강생·조교 등록, 엑셀 명단 업로드
- 사전조사, 팀 구성, 프로젝트 주제 제안과 투표
- 제안서 공동 작성, 팀원 동의, 교수 피드백
- 회의록과 할 일 관리, 중간보고서 작성·제출
- 마일스톤별 산출물 제출과 파일 관리
- 상호평가, 발표 평가, 성적 관리
- 분반 공지, 팀 메시지, 감사 로그
- 분반 자료의 엑셀·PDF·첨부파일 ZIP 내보내기

## 기술 스택과 모듈

Java 17, Spring Boot 3.4.5를 사용합니다. 데이터는 PostgreSQL에 저장하고,
Redis로 토큰 재발급과 폐기 정보를 관리합니다. 첨부파일은 AWS S3에 저장합니다.
조회에는 Spring Data JPA와 Querydsl을, 엑셀과 PDF 생성에는 Apache POI와 OpenPDF를 사용합니다.

Gradle 멀티 모듈로 구성되어 있으며, 서버는 세 개로 나누어 실행합니다.

| 모듈 | 역할 | 기본 포트 |
| --- | --- | --- |
| `aics-api` | 학생·팀 프로젝트 API | 8080 |
| `aics-admin` | 교수·조교의 수업 운영과 관리자 API | 8081 |
| `aics-auth` | 로그인, 토큰 재발급, 로그아웃 | 8082 |
| `aics-domain` | 엔티티, 저장소, 도메인 로직과 조회·변경 서비스 | — |
| `aics-common` | 공통 응답, 예외 처리, 보안 설정 | — |
| `aics-global-utils` | JWT, 파일 암호화, 로깅 등 공통 유틸리티 | — |
| `aics-infra` | 인프라 설정 | — |

요청 처리는 각 서버의 `presentation`에서 시작해 `application`의 파사드와
`aics-domain`의 서비스·저장소로 이어집니다. 세 서버는 도메인 모듈과 DB를 공유합니다.

## 로컬 실행

JDK 17과 PostgreSQL, Redis가 필요합니다. Gradle은 저장소의 Wrapper를 사용하면 됩니다.
아래 명령은 저장소 루트에서 실행합니다.

### 1. PostgreSQL과 Redis 준비

이미 실행 중인 인스턴스가 있다면 `.env`에 접속 정보를 맞춰주세요.
별도로 준비해야 한다면 Docker로 실행할 수 있습니다.

```bash
docker run -d --name aics-local-postgres \
  -e POSTGRES_DB=aics -e POSTGRES_USER=root -e POSTGRES_PASSWORD=root \
  -p 127.0.0.1:5432:5432 -v aics-local-pgdata:/var/lib/postgresql/data postgres:16.15

docker run -d --name aics-local-redis -p 127.0.0.1:6379:6379 redis:7.4.10
```

이후에는 `docker start aics-local-postgres aics-local-redis`로 다시 실행합니다.
로컬 DB 기본값은 `localhost:5432/aics`, 계정은 `root` / `root`이고,
Redis는 비밀번호 없이 `localhost:6379`로 접속합니다.

### 2. 환경변수 설정

[.env.example](.env.example)을 `.env`로 복사합니다. 기존 `.env`가 있다면 필요한 값만 확인하세요.

```bash
cp -n .env.example .env
```

아래 세 값은 `local` 프로필에서도 필요합니다. 예제 파일의 키는 교체해서 사용하세요.

| 변수 | 설정 방법 |
| --- | --- |
| `JWT_SECRET_KEY` | UTF-8 기준 최소 32바이트. `openssl rand -hex 32`로 생성 가능 |
| `JWT_ISSUER` | 토큰 발급자 이름. 로컬에서는 `aics-local` 사용 가능 |
| `FILE_SECRET_KEY` | UTF-8 기준 16·24·32바이트. `openssl rand -hex 16`으로 32바이트 문자열 생성 가능 |

세 서버는 같은 JWT 키와 발급자 값을 사용해야 합니다.
`local` 프로필은 루트 또는 상위 디렉터리의 `.env`에서 위 키와 아래 DB·Redis 설정을 읽습니다.
이 값들은 별도로 `source`할 필요가 없습니다.
DB나 Redis 설정이 기본값과 다르다면 같은 파일에 `DB_HOST`, `DB_PORT`, `DB_NAME`,
`DB_USERNAME`, `DB_PASSWORD`, `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD`를 추가합니다.

파일 업로드·다운로드를 확인하려면 `AWS_S3_BUCKET`, `AWS_S3_REGION`,
`AWS_S3_ACCESS_KEY`, `AWS_S3_SECRET_KEY`도 설정해야 합니다.
버킷 설정이 비어 있어도 서버는 실행할 수 있지만, 실제 파일 기능에는 S3 접근 권한이 필요합니다.

### 3. 서버 실행

각각 별도 터미널에서 실행합니다. 로그 파일은 로컬의 `logs` 디렉터리에 남기도록 지정했습니다.

```bash
./gradlew :aics-auth:bootRun --args='--spring.profiles.active=local --logging.file.name=./logs/aics-auth.log'
```

```bash
./gradlew :aics-api:bootRun --args='--spring.profiles.active=local --logging.file.name=./logs/aics-api.log'
```

```bash
./gradlew :aics-admin:bootRun --args='--spring.profiles.active=local --logging.file.name=./logs/aics-admin.log'
```

`local` 프로필은 `ddl-auto: update`로 테이블을 생성·변경합니다. 개발용 DB를 연결해서 사용하세요.
초기 사용자와 수업 데이터는 자동으로 생성되지 않습니다. 로컬 테스트 계정은 아래 절차로 준비합니다.

실행 후에는 각 서버의 Swagger에서 API를 확인할 수 있습니다.

- 학생 API: <http://localhost:8080/swagger-ui/index.html>
- 관리자 API: <http://localhost:8081/swagger-ui/index.html>
- 인증 API: <http://localhost:8082/swagger-ui/index.html>

### 4. 첫 관리자 설정

사용자 생성 API도 관리자 권한이 필요하므로, 빈 DB에서는 먼저 테스트 계정을 DB에 직접 추가합니다.
3단계에서 서버를 실행해 테이블이 생성된 뒤, **개발용 로컬 DB에서만** 아래 명령을 실행하세요.
아래 `<학번>`, `<이메일>`, `<이름>`, `<비밀번호>`, `<전화번호>`를 직접 정한 값으로 바꾸고,
DB 접속 정보도 로컬 설정에 맞춰주세요. 값에 작은따옴표(`'`)가 들어가면 SQL에서는 `''`로 적습니다.

```bash
docker exec -i aics-local-postgres psql -U root -d aics -v ON_ERROR_STOP=1 <<'SQL'
CREATE EXTENSION IF NOT EXISTS pgcrypto;

INSERT INTO "user" (
    student_number, email, name, password, global_role, phone,
    password_change_required, created_at, updated_at
) VALUES (
    '<학번>', '<이메일>', '<이름>',
    crypt('<비밀번호>', gen_salt('bf', 10)),
    'USER', '<전화번호>', FALSE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
)
ON CONFLICT (student_number) DO NOTHING;
SQL
```

[PostgreSQL `pgcrypto`](https://www.postgresql.org/docs/current/pgcrypto.html#PGCRYPTO-PASSWORD-HASHING-FUNCS)의
`crypt` 함수로 입력한 비밀번호를 BCrypt 해시로 저장합니다.
비밀번호는 UTF-8 기준 72바이트 이하로 정해주세요.
`<<'SQL'`의 작은따옴표는 입력값이 셸 변수 등으로 해석되는 것을 막으므로 그대로 사용하세요.
`INSERT 0 1`이면 생성된 것이고, `INSERT 0 0`이면 같은 학번이 이미 있어 건너뛴 것입니다.
기존 계정의 비밀번호나 삭제 상태는 바꾸지 않으므로, 이미 등록된 계정은 해당 계정의 비밀번호를 사용하세요.
호스트의 `psql`을 사용한다면 첫 줄을 `psql -h localhost -U root -d aics -v ON_ERROR_STOP=1 <<'SQL'`로 바꿉니다.

`password_change_required`는 비밀번호 변경을 강제할지 나타냅니다.
위 SQL은 직접 정한 비밀번호로 바로 테스트할 수 있도록 `FALSE`로 생성합니다.
`TRUE`이면 일반 API가 차단되며, 학생 API 서버의 `PUT /api/v1/users/{학번}/password`로
`currentPassword`와 새 `password`를 보내 비밀번호를 변경한 뒤 다시 로그인해야 합니다.
DB 값을 직접 `FALSE`로 바꿔도 기존 JWT에 변경 필요 상태가 남아 있으면 계속 차단되므로 다시 로그인하세요.

계정을 준비한 뒤 관리자 권한을 부여합니다. 기존 계정을 사용한다면 아래 학번을 해당 계정의 학번으로 바꿔주세요.

앞 단계에서 Docker로 PostgreSQL을 실행했다면 컨테이너의 `psql`을 사용합니다.

```bash
docker exec aics-local-postgres psql -U root -d aics -c "UPDATE \"user\" SET global_role = 'ADMIN' WHERE student_number = '<학번>';"
```

호스트에 PostgreSQL 클라이언트(`psql`)가 설치되어 있다면 아래 명령을 사용해도 됩니다.

```bash
psql -h localhost -U root -d aics -c "UPDATE \"user\" SET global_role = 'ADMIN' WHERE student_number = '<학번>';"
```

`UPDATE 1`이 출력되면 한 계정에 반영된 것입니다. `UPDATE 0`이면 해당 학번의 계정이 등록되어 있는지 확인하세요.
이미 로그인한 상태라면 로그아웃 후 다시 로그인해 관리자 권한이 반영된 토큰을 발급받습니다.

### 5. 인증과 요청

학번과 비밀번호로 auth 서버의 `POST /api/v1/auth/login`을 호출하면
`accessToken`, `refreshToken`이 HttpOnly 쿠키로 발급됩니다.
학생·관리자 API를 호출할 때도 이 쿠키를 함께 전송합니다.
관리자 기능은 사용자 역할과 담당 분반에 따라 접근 범위가 달라집니다.

브라우저에서는 쿠키가 전달되도록 `credentials: 'include'`를 사용합니다.
로그인을 제외한 상태 변경 요청에는 `XSRF-TOKEN` 쿠키 값을 `X-XSRF-TOKEN` 헤더에도 담아야 합니다.

로컬에서는 프론트엔드와 서버의 호스트 이름을 같게 맞춰주세요. 포트는 달라도 됩니다.
예를 들어 프론트엔드가 `http://localhost:5173`이면 API 요청도 `http://localhost:8080`으로 보냅니다.
`localhost`와 `127.0.0.1`을 섞으면 프론트엔드에서 서버의 `XSRF-TOKEN` 쿠키를 읽을 수 없어
상태 변경 요청이 거부될 수 있습니다. CORS 허용 설정만으로는 해결되지 않습니다.

프론트엔드 주소가 기본 허용 주소인 `http://localhost:5173`, `http://localhost:3000`과 다르면
각 서버를 실행할 터미널에서 먼저 `CORS_ALLOWED_ORIGINS`를 셸 환경변수로 설정하세요.
허용할 주소를 쉼표로 구분하며, 아래는 `http://localhost:4000`을 함께 허용하는 예시입니다.

```bash
export CORS_ALLOWED_ORIGINS=http://localhost:5173,http://localhost:3000,http://localhost:4000
```

이 값은 `.env`에 `CORS_ALLOWED_ORIGINS`로 적는 것만으로는 적용되지 않습니다.
이미 실행 중인 서버는 환경변수를 설정한 터미널에서 재시작하세요.

## 빌드와 테스트

```bash
# 전체 빌드
./gradlew build

# 전체 테스트
./gradlew test

# 특정 모듈 테스트
./gradlew :aics-admin:test
```

`src/testFixtures`에 있는 테스트도 Gradle의 `test` 작업에서 실행합니다.
PostgreSQL을 사용하는 Testcontainers 통합 테스트가 포함되어 있어 전체 테스트를 실행할 때는 Docker가 필요합니다.

## 관련 문서

- [배포 가이드](docs/deployment-guide.md): 개발 서버 배포, 운영 승격과 롤백

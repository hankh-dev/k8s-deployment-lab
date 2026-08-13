# k8s-deployment-lab

Spring Boot 애플리케이션을 쿠버네티스에 배포하면서 마주치는 문제를 직접 재현하고
해결한 기록. 코드보다 **무엇이 왜 깨졌는가**가 이 저장소의 내용이다.

## 구성

```
order-api (replicas 2) ──> mysql (ClusterIP)
     │
     └─ Modulith 모듈 2개: order → notification (이벤트 구독)
```

| | |
|---|---|
| Java | 21 |
| Spring Boot | 4.1.0 |
| Spring Modulith | 2.1.0 (이벤트 저장소 JDBC) |
| MyBatis | mybatis-spring-boot-starter 4.1.0, XML 매퍼 |
| DB | MySQL 8.4 (클러스터 내부 컨테이너) |
| 빌드 | Gradle, 멀티스테이지 Docker, layered jar |

### 엔드포인트

| 메서드 | 경로 | 비고 |
|---|---|---|
| GET | `/actuator/health` | |
| GET | `/actuator/health/liveness` | livenessProbe |
| GET | `/actuator/health/readiness` | readinessProbe |
| POST | `/orders` | **의도적으로 3초 지연** (배포 중 장애 실험용) |
| GET | `/orders` | |

---

## 알게 된 것

### 1. 버전 확인은 repo1의 maven-metadata.xml만 믿을 수 있다

`mybatis-spring-boot-starter`가 Boot 4.1을 지원하는지 확인하는 데만 세 개의
정보원이 서로 다른 답을 줬다.

| 정보원 | 답 | 실제 |
|---|---|---|
| GitHub README 호환성 표 | "4.1은 master 브랜치뿐" | ❌ 낡음 |
| `search.maven.org/solrsearch` API | 최신이 3.0.4 | ❌ 낡음 |
| `repo1.maven.org/.../maven-metadata.xml` | 4.1.0 있음 | ✅ |

결론적으로 **4.1.0이 Boot 4.1 정식 지원 버전**이다. 부모 POM이 근거다:

```xml
<mybatis-spring.version>4.1.0</mybatis-spring.version>
<spring-boot.version>4.1.0</spring-boot.version>
```

버전을 확인할 때는 POM 원문까지 내려가서 그 아티팩트가 실제로 무엇에 의존하는지를 본다.
README와 검색 API는 갱신이 늦는다.

### 2. start.spring.io도 최신이 아니다

Initializr 메타데이터의 `mybatis` 호환 범위가 `[4.0.0.RELEASE, 4.1.0.M1)`이라,
Boot 4.1을 고르면 MyBatis가 조용히 빠진다. Initializr로는 나머지만 받고
MyBatis는 검증한 좌표로 직접 추가했다.

### 3. Boot 4에서 스타터가 쪼개졌다

Initializr가 생성한 build.gradle에서 바로 드러난다.

- `spring-boot-starter-web` → **`spring-boot-starter-webmvc`**
- `spring-boot-starter-test` → **`-actuator-test`, `-webmvc-test`로 분리**
- `spring-boot-jdbc`, `spring-boot-sql`이 별도 아티팩트

MyBatis와 Modulith가 모두 같은 `spring-boot-jdbc:4.1.0`으로 수렴하는지
`./gradlew dependencies`로 확인하고 넘어갔다.

### 4. Modulith 2.x에서 애노테이션 패키지가 옮겨졌다

```java
// 1.x
import org.springframework.modulith.ApplicationModuleListener;
// 2.x
import org.springframework.modulith.events.ApplicationModuleListener;
```

`@EnableAsync`는 필요 없다. `EventPublicationAutoConfiguration$AsyncEnablingConfiguration`이
알아서 켜준다.

이벤트 레지스트리 테이블 생성은 **기본값이 꺼져 있다.** 켜야 한다.

```yaml
spring.modulith.events.jdbc.schema-initialization.enabled: true
```

### 5. layered jar 추출 방식이 예전 예제와 다르다

`-Djarmode=layertools`가 아니라 **`-Djarmode=tools`**다. 추출 결과 구조도 다르다.

```
extracted/
├── application/app.jar        ← Main-Class가 앱 클래스, Class-Path가 lib/ 참조
├── dependencies/lib/*.jar     ← 77개
├── spring-boot-loader/        ← 비어 있음 (이 방식은 loader를 안 거친다)
└── snapshot-dependencies/
```

각 레이어의 **내용물**을 같은 디렉터리에 풀어야 `lib/`가 jar 옆에 놓여 Class-Path가 맞는다.
`JarLauncher`를 거치지 않으므로 기동도 조금 빠르다.

### 6. MySQL보다 앱이 먼저 뜨면 앱이 죽는다 — startupProbe로는 못 막는다

kind에 처음 올렸을 때 `order-api` 파드가 **3번씩 재시작**했다.

```
Error exitCode=1
Caused by: java.net.ConnectException: Connection refused
```

`spring.sql.init`과 HikariCP가 기동 시점에 DB를 요구하는데 MySQL이 아직 안 떠서
JVM이 그대로 종료된 것이다. **프로세스가 죽어버리므로 startupProbe는 도움이 안 된다.**
probe는 살아 있는 프로세스를 검사하는 물건이지, 죽은 프로세스를 되살리지 않는다.

docker compose에서는 `depends_on: condition: service_healthy`가 막아주던 문제인데
쿠버네티스에는 대응물이 없다. initContainer로 직접 기다리게 했다.

```yaml
initContainers:
  - name: wait-for-mysql
    image: mysql:8.4          # 이미 받아둔 이미지를 재사용해 pull을 늘리지 않는다
    command: ["sh","-c","until mysqladmin ping -h mysql --silent; do sleep 2; done"]
```

전체를 지우고 다시 배포해 MySQL과 앱이 동시에 콜드 스타트하는 상황을 재현한 결과
`RESTARTS 0`으로 떴다. initContainer는 약 10초 대기했다.

### 7. 롤링 업데이트 중 요청이 실제로 유실된다 (preStop 없는 상태의 베이스라인)

클러스터 **내부**에서 부하를 걸고(port-forward는 파드 재시작 시 끊겨 결과를 오염시킨다)
`kubectl rollout restart`를 실행했다. kind와 EKS에서 같은 조건으로 250건씩 측정했다.

| 환경 | 200 | 실패(`000`) | 실패율 |
|---|---|---|---|
| kind (로컬 단일 노드) | 248 | 2 | 0.8% |
| **EKS** (m7i-flex.large 1대) | 246 | 4 | **1.6%** |

주의할 점은 이게 **5xx가 아니라 `000`**, 즉 응답을 못 받고
연결 자체가 끊어진 것이라는 점이다. 파드는 종료를 시작했는데 kube-proxy의 엔드포인트에서는
아직 빠지지 않아 트래픽이 계속 흘러든 전형적인 레이스다.

EKS 쪽 실패율이 두 배인 게 의미 있다. kind는 단일 프로세스 안의 가상 노드라
엔드포인트 전파가 거의 즉시 일어나지만, EKS는 실제 네트워크를 거치므로
전파 지연이 더 크다. **로컬에서 문제가 안 보인다고 안심하면 안 된다는 뜻이다.**

앱에 graceful shutdown을 켜둔 것만으로는 부족하다. 엔드포인트 전파가 끝날 때까지
종료를 늦추는 preStop hook이 필요하다. 그 비교 실험이 다음 항목이다.

### 8. 노드 크기는 requests 합계에서 역산한다 — 그리고 allocatable은 생각보다 작다

`requests`를 limits와 같은 1Gi로 두면 노드 한 대에 replicas 2 + surge 파드가 들어갈
자리가 없어 롤링 업데이트가 멈춘다. requests 512Mi, limits 1Gi로 뒀다.
JVM 힙은 limits 기준으로 잡힌다(`-XX:MaxRAMPercentage=75.0` → 768Mi).

노드를 고를 때 **인스턴스 스펙의 메모리를 그대로 쓸 수 있다고 계산하면 틀린다.**
EKS가 kubelet/시스템 몫을 떼어간다.

```
t3.small: 2048Mi
  - kube-reserved   ≈ 376Mi   (255Mi + 11Mi × maxPods(11))
  - eviction 임계    ≈ 100Mi
  = allocatable     ≈ 1572Mi
```

이 워크로드의 requests 합계는 약 1.7Gi다(mysql 512Mi + order-api 512Mi × 2 +
coredns 140Mi + aws-node 등). **t3.small 1대에는 안 들어간다.** 2대로 나눴다.

처음엔 m7i-flex.large(8 GiB) 1대로 띄웠는데 메모리 사용률이 23%에 그쳤다.
프리티어 대상 중 가장 큰 걸 골랐던 것이라 낭비였다.

| 구성 | 시간당 | 메모리 |
|---|---|---|
| m7i-flex.large × 1 | $0.1177 | 8 GiB (23% 사용) |
| c7i-flex.large × 1 | $0.0958 | 4 GiB |
| **t3.small × 2** | **$0.052** | 2 GiB × 2 |
| t3.small × 1 | $0.026 | 들어가지 않음 |

t3.small 2대로 바꿔 **시간당 $0.0657을 아꼈다**(56% 절감). 덤으로 파드가 실제로
두 노드에 분산되어 단일 노드 때보다 스케줄링·롤링 업데이트 관찰이 현실에 가까워졌다.

노드그룹 교체는 **새 노드그룹을 먼저 만들고 기존 것을 지우는 순서**로 한다.
`eksctl delete nodegroup`이 drain을 수행하므로 파드가 새 노드로 옮겨간 뒤 노드가 사라진다.
반대로 하면 파드가 갈 곳이 없다.

### 9. Free Plan 계정 + EKS 관리형 노드그룹 = 에러 없이 무한 대기

오늘 가장 오래 잡아먹은 문제다. 결론부터 쓰면 **AWS Free Plan 계정은 프리티어 대상
인스턴스 타입만 launch할 수 있는데, `t3.medium`은 대상이 아니다.**

```
InvalidParameterCombination: The specified instance type is not eligible for Free Tier.
```

이 에러는 `aws ec2 run-instances`를 직접 호출해야 볼 수 있다.
**EKS 관리형 노드그룹은 이 에러를 전혀 표면화하지 않는다.**

컨트롤 플레인은 `ACTIVE`가 됐는데 **노드가 한 대도 뜨지 않았다.**

```
status: CREATING            ← 실패가 아니다
health.issues: []           ← 문제 없다고 나온다
EC2 인스턴스: 0대
ASG: 생성조차 안 됨
CloudFormation CREATE_FAILED 이벤트: 없음
```

eksctl은 25분 대기 후 `exceeded max wait time`으로 포기했지만 AWS 쪽 상태는
계속 `CREATING`이었다. 실패로 떨어지지 않으니 어느 로그에도 원인이 남지 않는다.

#### 틀린 길로 샌 과정

처음엔 Spot 용량 부족으로 판단하고 On-Demand로 바꿨다. **On-Demand도 똑같이 멈췄다.**
그제서야 Spot이 원인이 아니라는 걸 알았고, 25분을 더 날렸다.

배제한 가설들:

| 가설 | 확인 결과 |
|---|---|
| Spot 용량 부족 | On-Demand도 동일하게 실패 |
| AZ에 t3.medium 없음 | 네 AZ 모두 제공됨 |
| vCPU 서비스 쿼터 부족 | 한도 32, 여유 있음 |
| k8s 1.34용 노드 AMI 부재 | `ami-03d5a47b66455b2d9` 존재 |
| 서브넷 IP 고갈 | 8187개 여유 |
| 서브넷에 인터넷 경로 없음 | IGW 라우트 있음, 퍼블릭 IP 자동할당 켜짐 |
| 서비스 연결 역할 누락 | EKS/Nodegroup/AutoScaling SLR 모두 존재 |
| 노드 IAM 역할 정책 누락 | WorkerNode / CNI / ECR / SSM 모두 부착됨 |
| 신규 계정 미활성화 | t3.micro는 30초 만에 정상 launch |

#### 원인을 찾은 방법

**EKS를 거치지 않고 EC2를 직접 호출한 것**이 결정적이었다.
관리형 노드그룹이라는 추상화가 에러를 삼키고 있었으므로, 그 아래로 내려가야 했다.

```bash
aws ec2 run-instances --instance-type t3.medium ...
# InvalidParameterCombination: The specified instance type is not eligible for Free Tier.
```

주의: **`--dry-run`으로는 못 잡는다.** dry-run은 권한과 파라미터만 검사하고
프리티어 제한은 통과시킨다(`Request would have succeeded`). 실제로 launch해봐야 한다.

#### 해결

프리티어 대상 타입은 이렇게 조회한다.

```bash
aws ec2 describe-instance-types --filters "Name=free-tier-eligible,Values=true"
```

| 타입 | vCPU | 메모리 | 비고 |
|---|---|---|---|
| m7i-flex.large | 2 | 8 GiB | 4개 AZ 전부 지원 |
| c7i-flex.large | 2 | 4 GiB | ap-northeast-2a, 2c 미지원 |
| **t3.small** | 2 | 2 GiB | 4개 AZ 전부 지원 |
| t4g.small / t4g.micro | 2 | 2 / 1 GiB | **ARM64** — amd64 이미지와 불일치 |

급한 김에 m7i-flex.large로 띄웠지만 이 워크로드에는 과했다.
최종 구성은 **t3.small 2대**다. 그 산정 과정은 위 8번에 있다.

`t4g.*`를 골랐다면 이번엔 진짜 `exec format error`를 만났을 것이다.
프리티어라는 제약이 아키텍처 제약과 겹치는 지점이라 주의가 필요하다.

#### 교훈

- **추상화가 에러를 삼키면 한 겹 아래로 내려간다.** EKS 노드그룹이 침묵하면
  EC2 API를 직접 때려본다.
- **`--dry-run`을 신뢰하지 않는다.** 계정 플랜 제한은 실제 호출에서만 드러난다.
- **10분 규칙.** 관리형 노드그룹은 보통 3~5분이면 뜬다. 10분이 넘어가면
  기다릴 게 아니라 원인을 찾아야 한다. 컨트롤 플레인은 노드가 0대여도 $0.10/h가 나간다.
- 원인 조사는 대부분 무료다(쿼터, AMI, 서브넷, IAM, 인스턴스 타입 조회).
  클러스터를 켜둔 채 조사할 이유가 없다.

### 10. EKS 콘솔의 `Unauthorized` — IAM 권한과 쿠버네티스 RBAC은 별개다

AWS 콘솔에서 클러스터 리소스를 보려는데 이렇게 나왔다.

```
리소스 로드 중 오류 발생
Unauthorized
```

**루트 사용자로 로그인했는데도** 안 보인다. AWS 최고 권한과 쿠버네티스 권한은 다른 축이기
때문이다. 콘솔은 `kubectl get pods`에 해당하는 k8s API를 호출하는데, 거기서 거부당한 것이다.

EKS는 **클러스터 생성자에게만** 암묵적으로 `system:masters`를 준다. 이 클러스터는
eksctl을 실행한 `user/user`가 만들었으므로 그 사용자만 접근 가능했다.

`authenticationMode`가 `API_AND_CONFIG_MAP`이면 액세스 엔트리로 등록한다
(예전 `aws-auth` ConfigMap 방식보다 이쪽이 현재 권장 방식이다).

```bash
aws eks create-access-entry --cluster-name deployment-lab \
  --principal-arn arn:aws:iam::<ACCOUNT_ID>:root --type STANDARD

aws eks associate-access-policy --cluster-name deployment-lab \
  --principal-arn arn:aws:iam::<ACCOUNT_ID>:root \
  --policy-arn arn:aws:eks::aws:cluster-access-policy/AmazonEKSClusterAdminPolicy \
  --access-scope type=cluster
```

**`create-access-entry`만 하면 권한이 0이다.** 엔트리는 "이 주체를 안다"는 등록일 뿐이고,
`associate-access-policy`까지 해야 실제 권한이 생긴다. 여기서 한 번 헛짚기 쉽다.

현재 인증 모드와 등록된 주체는 이렇게 확인한다.

```bash
aws eks describe-cluster --name deployment-lab --query 'cluster.accessConfig'
aws eks list-access-entries --cluster-name deployment-lab
```

부수적으로, 실패해서 삭제한 노드그룹(`spot-ng`, `ondemand-ng`)의 **액세스 엔트리가
IAM 역할이 사라진 뒤에도 남아 있었다.** 클러스터를 지우지 않고 노드그룹만 갈아끼울 때는
이런 찌꺼기가 쌓이므로 `list-access-entries`로 한 번 훑어보는 게 좋다.

---

## 실행

### 로컬 (docker compose)

```bash
cp .env.example .env      # 값을 채운다. .env는 커밋하지 않는다
docker compose up -d --build
curl localhost:8080/actuator/health
curl -X POST localhost:8080/orders -H 'Content-Type: application/json' \
  -d '{"customerName":"홍길동","product":"키보드","quantity":1,"amount":50000}'
```

### kind

```bash
kind create cluster --name deployment-lab
docker build -t deployment-lab:local .
kind load docker-image deployment-lab:local --name deployment-lab

kubectl apply -f k8s/namespace.yaml
# Secret은 YAML로 남기지 않고 명령으로 만든다
source .env
kubectl -n deployment-lab create secret generic db-credentials \
  --from-literal=mysql-root-password="$MYSQL_ROOT_PASSWORD" \
  --from-literal=mysql-database="$MYSQL_DATABASE" \
  --from-literal=mysql-user="$MYSQL_USER" \
  --from-literal=mysql-password="$MYSQL_PASSWORD"
kubectl apply -f k8s/mysql.yaml -f k8s/app.yaml
kubectl -n deployment-lab port-forward svc/order-api 18080:80
```

kind에는 클라우드 로드밸런서가 없어 `order-api` 서비스의 EXTERNAL-IP는 계속
`<pending>`이다. 정상이며, port-forward로 접근한다.

### EKS

```bash
eksctl create cluster -f cluster.yaml
./scripts/build-and-push.sh
kubectl apply -f k8s/namespace.yaml
source .env && kubectl -n deployment-lab create secret generic db-credentials \
  --from-literal=mysql-root-password="$MYSQL_ROOT_PASSWORD" \
  --from-literal=mysql-database="$MYSQL_DATABASE" \
  --from-literal=mysql-user="$MYSQL_USER" \
  --from-literal=mysql-password="$MYSQL_PASSWORD"
kubectl apply -f k8s/mysql.yaml -f k8s/app.yaml
kubectl -n deployment-lab set image deployment/order-api order-api=<ECR_URI>:<TAG>
```

#### 삭제 — 순서가 중요하다

```bash
# 1. LoadBalancer 서비스를 먼저 지운다
kubectl -n deployment-lab delete svc order-api
# 2. ELB가 실제로 회수됐는지 확인한 뒤에
aws elb describe-load-balancers --query 'length(LoadBalancerDescriptions)'
# 3. 클러스터를 지운다
eksctl delete cluster -f cluster.yaml
```

Service(type: LoadBalancer)가 만든 ELB는 쿠버네티스가 관리하는 리소스라
CloudFormation이 모른다. 남아 있으면 VPC 삭제가 막히고, 최악의 경우
클러스터는 사라졌는데 **ELB만 남아 계속 과금된다.**

삭제 후 확인:

```bash
aws ec2 describe-instances --filters "Name=instance-state-name,Values=running"
aws ec2 describe-volumes --filters "Name=status,Values=available"   # 고아 볼륨
aws ec2 describe-addresses --query 'Addresses[?AssociationId==null]' # 미사용 EIP
aws elb describe-load-balancers
aws cloudformation describe-stacks --query 'Stacks[?contains(StackName,`deployment-lab`)]'
```

> 이미지는 반드시 `linux/amd64`로 빌드한다. 개발 머신이 Apple Silicon이고
> 노드가 t3(x86_64)라 그냥 빌드하면 `exec format error`로 죽는다.
> `scripts/build-and-push.sh`에 `--platform linux/amd64`가 고정돼 있다.

---

## 다음에 할 것

- [ ] preStop hook 유무에 따른 배포 중 실패율 비교 (k6) — 위 7번의 0.8%가 베이스라인
- [ ] ALB Ingress + AWS Load Balancer Controller + IRSA
- [ ] Aurora MySQL + Secrets Manager 연동
- [ ] Redis 캐싱 (`@Cacheable`)
- [ ] 2-tier 캐시 (Caffeine L1 + Redis L2), Pub/Sub 무효화 전파
- [ ] k6 부하테스트 → 병목 분석(HikariCP, 슬로우 쿼리) → 개선 전후 측정
- [ ] 롤링 업데이트 시 캐시 콜드스타트 / cache stampede 실험
- [ ] HPA + 부하테스트
- [ ] Modulith 이벤트 발행 레지스트리와 graceful shutdown의 관계
      (종료 중 미완료 이벤트 처리)

#!/usr/bin/env bash
# ECR로 보낼 이미지를 빌드해서 푸시한다.
#
# --platform linux/amd64 는 협상 대상이 아니다.
# 개발 머신이 Apple Silicon(arm64)이고 EKS 노드가 t3(x86_64)라, 이 옵션 없이 빌드하면
# 파드가 `exec format error`로 죽는다.
# Apple Silicon에서는 이 빌드가 에뮬레이션으로 돌아 로컬 빌드보다 느리다. 정상이다.
set -euo pipefail

REGION="${AWS_REGION:-ap-northeast-2}"
REPO="deployment-lab"
TAG="${1:-$(git rev-parse --short HEAD 2>/dev/null || echo latest)}"

ACCOUNT_ID="$(aws sts get-caller-identity --query Account --output text)"
REGISTRY="${ACCOUNT_ID}.dkr.ecr.${REGION}.amazonaws.com"
IMAGE="${REGISTRY}/${REPO}:${TAG}"

echo "==> 리포지토리 확인/생성: ${REPO}"
aws ecr describe-repositories --region "${REGION}" --repository-names "${REPO}" >/dev/null 2>&1 \
  || aws ecr create-repository --region "${REGION}" --repository-name "${REPO}" >/dev/null

echo "==> ECR 로그인: ${REGISTRY}"
aws ecr get-login-password --region "${REGION}" \
  | docker login --username AWS --password-stdin "${REGISTRY}"

echo "==> 빌드 + 푸시 (linux/amd64): ${IMAGE}"
docker buildx build \
  --platform linux/amd64 \
  --tag "${IMAGE}" \
  --push \
  .

echo
echo "완료: ${IMAGE}"
echo
echo "배포에 반영하려면:"
echo "  kubectl -n deployment-lab set image deployment/order-api order-api=${IMAGE}"
echo "  kubectl -n deployment-lab rollout status deployment/order-api"

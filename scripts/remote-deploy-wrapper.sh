#!/usr/bin/env bash
# 受控宿主机部署包装器模板（建议以 root:root 0750 安装至 /usr/local/sbin/clone-me-deploy）。
# 配合专用非 root 部署账号的 authorized_keys `restrict,command="sudo -n /usr/local/sbin/clone-me-deploy"`
# 与精确 sudoers 规则使用，避免向 CI 暴露通用 root/sudo 权限，且不在宿主机磁盘持久化 ACR 密码。
set -euo pipefail
umask 077

[[ $EUID -eq 0 ]] || { echo 'clone-me-deploy must run as root.' >&2; exit 1; }

task_conf="${CLONE_DEPLOY_CONF:-/etc/clone-me-deploy.conf}"
[[ -f "$task_conf" ]] || { echo "Missing deploy wrapper config: $task_conf" >&2; exit 1; }

# 按纯文本逐行解析白名单配置，绝不 source 或 eval。
task_allowed_prefix=""
task_runtime_dir="/srv/clone-me/runtime"
task_health_url="https://localhost:18443/api/health/ready"
task_health_ca="/srv/clone-me/certificates/ca.crt"
task_public_health_url=""

while IFS= read -r task_line || [[ -n "$task_line" ]]; do
  task_line="${task_line%$'\r'}"
  [[ -z "$task_line" || "$task_line" =~ ^[[:space:]]*# ]] && continue
  if [[ "$task_line" =~ ^([A-Z0-9_]+)=(.*)$ ]]; then
    task_key="${BASH_REMATCH[1]}"
    task_val="${BASH_REMATCH[2]}"
    case "$task_key" in
      ALLOWED_IMAGE_PREFIX) task_allowed_prefix="$task_val" ;;
      RUNTIME_DIR) task_runtime_dir="$task_val" ;;
      HEALTH_URL) task_health_url="$task_val" ;;
      HEALTH_CA) task_health_ca="$task_val" ;;
      PUBLIC_HEALTH_URL) task_public_health_url="$task_val" ;;
      *) echo "Unsupported key in $task_conf: $task_key" >&2; exit 1 ;;
    esac
  else
    echo "Invalid line in $task_conf" >&2
    exit 1
  fi
done < "$task_conf"

[[ -n "$task_allowed_prefix" ]] || { echo 'ALLOWED_IMAGE_PREFIX must be configured.' >&2; exit 1; }
[[ "$task_runtime_dir" == /* && -f "$task_runtime_dir/scripts/deploy.sh" ]] || {
  echo "Invalid RUNTIME_DIR: $task_runtime_dir" >&2
  exit 1
}

# 支持两种调用方式：
# 1) CI 通过 SSH stdin 传入三行：IMAGE_DIGEST、ACR_PULL_USERNAME、ACR_PULL_PASSWORD
# 2) 管理员本机手动传参：clone-me-deploy <IMAGE_DIGEST>（可选经 stdin 传入两行 ACR 凭据）
task_image=""
task_acr_user=""
task_acr_pass=""
if [[ $# -eq 1 ]]; then
  task_image="$1"
  if [[ ! -t 0 ]]; then
    IFS= read -r task_acr_user || true
    IFS= read -r task_acr_pass || true
  fi
elif [[ $# -eq 0 ]]; then
  IFS= read -r task_image || true
  IFS= read -r task_acr_user || true
  IFS= read -r task_acr_pass || true
else
  echo 'Usage: clone-me-deploy [registry/namespace/repo@sha256:digest]' >&2
  exit 1
fi

task_image="${task_image%$'\r'}"
task_acr_user="${task_acr_user%$'\r'}"
task_acr_pass="${task_acr_pass%$'\r'}"

if [[ "$task_image" != "${task_allowed_prefix}@sha256:"* ]]; then
  echo 'Rejected image outside ALLOWED_IMAGE_PREFIX.' >&2
  exit 1
fi
task_digest_hex="${task_image#${task_allowed_prefix}@sha256:}"
[[ "$task_digest_hex" =~ ^[a-f0-9]{64}$ ]] || {
  echo 'Rejected invalid sha256 image digest.' >&2
  exit 1
}

task_docker_cfg="$(mktemp -d /tmp/clone-me-docker.XXXXXXXX)"
trap 'rm -rf -- "$task_docker_cfg"' EXIT
chmod 700 "$task_docker_cfg"

if [[ -n "$task_acr_user" || -n "$task_acr_pass" ]]; then
  [[ -n "$task_acr_user" && -n "$task_acr_pass" ]] || {
    echo 'Both ACR username and password are required when authenticating.' >&2
    exit 1
  }
  task_registry="${task_allowed_prefix%%/*}"
  printf '%s\n' "$task_acr_pass" | DOCKER_CONFIG="$task_docker_cfg" docker login "$task_registry" -u "$task_acr_user" --password-stdin >/dev/null
  unset task_acr_pass
fi

DOCKER_CONFIG="$task_docker_cfg" bash "$task_runtime_dir/scripts/deploy.sh" "$task_image" </dev/null

# 校验运行中的 app 容器镜像 ID 与刚刚拉取的目标不可变镜像完全一致。
cd -- "$task_runtime_dir"
source "$task_runtime_dir/scripts/lib-deploy.sh"
task_expected_id="$(docker image inspect --format '{{.Id}}' "$task_image")"
task_container_id="$(dc ps -q app)"
[[ -n "$task_container_id" ]] || { echo 'App container is not running after deploy.' >&2; exit 1; }
task_running_id="$(docker inspect --format '{{.Image}}' "$task_container_id")"
[[ "$task_running_id" == "$task_expected_id" ]] || {
  echo "Running container image mismatch: expected $task_expected_id, got $task_running_id" >&2
  exit 1
}

if [[ -n "$task_health_url" ]]; then
  task_curl_args=(--fail --silent --show-error --max-time 15)
  if [[ -n "$task_health_ca" && -f "$task_health_ca" ]]; then
    task_curl_args+=(--cacert "$task_health_ca")
  fi
  task_ready="$(curl "${task_curl_args[@]}" "$task_health_url")"
  echo "$task_ready" | grep -q '"status":"UP"' || {
    echo "Internal health endpoint check failed: $task_ready" >&2
    exit 1
  }
fi

if [[ -n "$task_public_health_url" ]]; then
  task_pub_ready="$(curl --fail --silent --show-error --max-time 15 "$task_public_health_url")"
  echo "$task_pub_ready" | grep -q '"status":"UP"' || {
    echo "Public health endpoint check failed: $task_pub_ready" >&2
    exit 1
  }
fi

echo "Verified deployment: image=${task_image} image_id=${task_running_id}"

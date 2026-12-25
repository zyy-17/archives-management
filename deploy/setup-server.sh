#!/usr/bin/env bash
set -euo pipefail

# 一键部署脚本：适用于 Ubuntu 24.04 (2核4G)
# 前提：已把 archives-bundle.tar.gz 解压到 /root/archives-bundle

BUNDLE_DIR="${1:-/root/archives-bundle}"
APP_DIR="/opt/archives"

echo "=== [1/7] 检查安装包目录: ${BUNDLE_DIR} ==="
test -f "${BUNDLE_DIR}/backend/archives-backend-1.0.0.jar" || { echo "缺少后端 jar!"; exit 1; }
test -d "${BUNDLE_DIR}/frontend/dist" || { echo "缺少前端 dist!"; exit 1; }
test -f "${BUNDLE_DIR}/ocr-service/main.py" || { echo "缺少 ocr-service!"; exit 1; }

echo "=== [2/7] 配置 2GB Swap（防止 OCR 峰值 OOM） ==="
if ! swapon --show | grep -q '/swapfile'; then
  fallocate -l 2G /swapfile || dd if=/dev/zero of=/swapfile bs=1M count=2048
  chmod 600 /swapfile
  mkswap /swapfile
  swapon /swapfile
  grep -q '/swapfile' /etc/fstab || echo '/swapfile none swap sw 0 0' >> /etc/fstab
fi
free -h

echo "=== [3/7] 安装基础依赖（Nginx / MySQL 8 / Python / OpenCV 运行库） ==="
export DEBIAN_FRONTEND=noninteractive
apt-get update -y
apt-get install -y nginx mysql-server python3-venv python3-pip libgl1 libglib2.0-0 libgomp1 curl wget gpg ca-certificates openssl

echo "=== [4/7] 安装 JDK 25 运行时 ==="
if ! java -version 2>&1 | grep -q 'version "25'; then
  if apt-cache show openjdk-25-jre-headless >/dev/null 2>&1; then
    apt-get install -y openjdk-25-jre-headless
  else
    CODENAME="$(. /etc/os-release && echo "${VERSION_CODENAME}")"
    wget -qO - https://packages.adoptium.net/artifactory/api/gpg/key/public | gpg --dearmor --yes -o /etc/apt/trusted.gpg.d/adoptium.gpg
    echo "deb https://mirrors.tuna.tsinghua.edu.cn/Adoptium/deb ${CODENAME} main" > /etc/apt/sources.list.d/adoptium.list
    if ! (apt-get update -y && apt-get install -y temurin-25-jre); then
      echo "清华 Adoptium 源未命中，切换官方源重试..."
      echo "deb https://packages.adoptium.net/artifactory/deb ${CODENAME} main" > /etc/apt/sources.list.d/adoptium.list
      apt-get update -y && apt-get install -y temurin-25-jre
    fi
  fi
fi
java -version

echo "=== [5/7] 拷贝应用文件、数据与 Python OCR 环境 ==="
mkdir -p "${APP_DIR}/backend" "${APP_DIR}/frontend" "${APP_DIR}/ocr-service" "${APP_DIR}/storage/archives"
cp -f "${BUNDLE_DIR}/backend/archives-backend-1.0.0.jar" "${APP_DIR}/backend/"
rm -rf "${APP_DIR}/frontend/dist"
cp -r "${BUNDLE_DIR}/frontend/dist" "${APP_DIR}/frontend/dist"
cp -f "${BUNDLE_DIR}/ocr-service/main.py" "${BUNDLE_DIR}/ocr-service/parser.py" "${BUNDLE_DIR}/ocr-service/requirements.txt" "${APP_DIR}/ocr-service/"

if [ -d "${BUNDLE_DIR}/storage/archives" ]; then
  cp -rn "${BUNDLE_DIR}/storage/archives/." "${APP_DIR}/storage/archives/" || true
fi

if [ ! -x "${APP_DIR}/ocr-service/.venv/bin/python" ]; then
  python3 -m venv "${APP_DIR}/ocr-service/.venv"
fi
"${APP_DIR}/ocr-service/.venv/bin/pip" install --upgrade pip -i https://pypi.tuna.tsinghua.edu.cn/simple
"${APP_DIR}/ocr-service/.venv/bin/pip" install -r "${APP_DIR}/ocr-service/requirements.txt" -i https://pypi.tuna.tsinghua.edu.cn/simple

echo "=== [6/7] 初始化 MySQL 8 与应用专用账号（随机强密码） ==="
systemctl enable --now mysql

LOCAL_CFG="${APP_DIR}/backend/application-local.yml"
if [ ! -f "${LOCAL_CFG}" ]; then
  DB_PASS="$(openssl rand -hex 12)"
  JWT_SECRET="$(openssl rand -hex 32)"
  mysql -u root <<SQL
CREATE DATABASE IF NOT EXISTS archives_management DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER IF NOT EXISTS 'archives_app'@'127.0.0.1' IDENTIFIED BY '${DB_PASS}';
ALTER USER 'archives_app'@'127.0.0.1' IDENTIFIED BY '${DB_PASS}';
GRANT ALL PRIVILEGES ON archives_management.* TO 'archives_app'@'127.0.0.1';
CREATE USER IF NOT EXISTS 'archives_app'@'localhost' IDENTIFIED BY '${DB_PASS}';
ALTER USER 'archives_app'@'localhost' IDENTIFIED BY '${DB_PASS}';
GRANT ALL PRIVILEGES ON archives_management.* TO 'archives_app'@'localhost';
FLUSH PRIVILEGES;
SQL
  cat > "${LOCAL_CFG}" <<YAML
spring:
  datasource:
    url: jdbc:mysql://127.0.0.1:3306/archives_management?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true
    username: archives_app
    password: "${DB_PASS}"
    driver-class-name: com.mysql.cj.jdbc.Driver

archive:
  storage-root: /opt/archives/storage
  ocr-service-url: http://127.0.0.1:8009
  jwt:
    secret: "${JWT_SECRET}"
YAML
  chmod 600 "${LOCAL_CFG}"
fi

# 导入数据库（仅在 student_profile 表不存在或为空时导入，避免重跑覆盖线上新数据）
TABLE_EXISTS="$(mysql -N -u root -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='archives_management' AND table_name='student_profile';" || echo 0)"
if [ "${TABLE_EXISTS}" = "0" ]; then
  if [ -f "${BUNDLE_DIR}/sql/archives_50.sql" ]; then
    echo "导入 50 份演示数据..."
    mysql -u root archives_management < "${BUNDLE_DIR}/sql/archives_50.sql"
  elif [ -f "${BUNDLE_DIR}/sql/schema.sql" ]; then
    echo "导入空表结构..."
    mysql -u root < "${BUNDLE_DIR}/sql/schema.sql"
  fi
fi

# 优化权限：确保 Nginx 可读前端文件
chmod -R a+rX "${APP_DIR}/frontend/dist"

echo "=== [7/7] 配置并启动 systemd 服务与 Nginx ==="
cp -f "${BUNDLE_DIR}/deploy/archives-ocr.service" /etc/systemd/system/
cp -f "${BUNDLE_DIR}/deploy/archives-backend.service" /etc/systemd/system/
systemctl daemon-reload
systemctl enable --now archives-ocr archives-backend

rm -f /etc/nginx/sites-enabled/default
cp -f "${BUNDLE_DIR}/deploy/nginx.conf" /etc/nginx/sites-available/archives
ln -sf /etc/nginx/sites-available/archives /etc/nginx/sites-enabled/archives
nginx -t
systemctl enable --now nginx
systemctl reload nginx

echo "=== 等待服务就绪并自检 ==="
for i in $(seq 1 25); do
  OCR_OK=$(curl -sS -m 2 http://127.0.0.1:8009/health || true)
  BE_OK=$(curl -sS -m 2 http://127.0.0.1:8080/api/health || true)
  if echo "${OCR_OK}" | grep -q '"status":"ok"' && echo "${BE_OK}" | grep -q '"code":200'; then
    echo "[OK] OCR 健康: ${OCR_OK}"
    echo "[OK] 后端健康: ${BE_OK}"
    break
  fi
  sleep 2
done
echo "[OK] Nginx 代理检查:"
curl -sS -m 3 http://127.0.0.1/api/health || true
echo ""
echo "=========================================================="
echo "部署完成！请确认阿里云安全组已放行 TCP 80（以及可选 443）。"
echo "浏览器访问: https://<SERVER_IP>/login（请替换为你的公网 IP 或已绑定域名）"
echo "强烈建议登录后立刻修改 admin 默认密码！"
echo "=========================================================="

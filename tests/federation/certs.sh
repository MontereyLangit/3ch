#!/bin/sh
# 検証用の認証局とサーバ証明書を tests/federation/.certs/ に作る（この認証局はコンテナと wrangler dev だけが信頼する）
set -eu
cd "$(dirname "$0")"
mkdir -p .certs && cd .certs
[ -f server.pem ] && exit 0
openssl req -x509 -newkey rsa:2048 -nodes -days 365 -subj '/CN=3ch federation test CA' -keyout ca.key -out ca.pem
openssl req -newkey rsa:2048 -nodes -subj '/CN=3ch.localhost' -keyout server.key -out server.csr
printf 'subjectAltName=DNS:3ch.localhost,DNS:mastodon.localhost,DNS:misskey.localhost,DNS:lemmy.localhost\n' > san.txt
openssl x509 -req -in server.csr -CA ca.pem -CAkey ca.key -CAcreateserial -days 365 -extfile san.txt -out server.pem
chmod 644 ./*.pem ./*.key

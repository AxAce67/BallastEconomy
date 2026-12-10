# Web ページを HTTPS で公開する

Ballast の Web ページは、初期設定では `127.0.0.1:8130`（このマシンだけ）で待ち受けます。プレイヤーに公開するときは、
前にリバースプロキシを置いて HTTPS にしてください。Ballast 自身は HTTPS を話しません。

ログインのリンクには使い捨ての鍵が入り、ログイン後はクッキーで本人を確かめます。HTTP のまま公開すると、
途中の経路でこれらを盗み見られるおそれがあります。

## 1. config.yml

```yaml
web:
  enabled: true
  bind: "127.0.0.1"                    # プロキシと同じマシンなら 127.0.0.1 のまま
  port: 8130
  url: "https://money.example.com"     # プレイヤーが開くアドレス
```

- `url` が `https://` で始まると、クッキーに `Secure` が付き、HTTPS でしか送られなくなります。
- 複数台構成では、Web を有効にするのは 1 台だけです。ほかのサーバーにも同じ `url` を書くと、`/web` でそのアドレスのリンクを出します。
- プロキシが別のマシンにあるときは、`bind` をそのマシンから届くアドレスにして、ファイアウォールでプロキシ以外からの 8130 番を閉じてください。

## 2. Caddy（いちばん簡単）

証明書は Caddy が自動で取って更新します。

```
money.example.com {
    reverse_proxy 127.0.0.1:8130
}
```

## 3. nginx

証明書は certbot などで用意します。

```nginx
server {
    listen 443 ssl;
    server_name money.example.com;
    ssl_certificate     /etc/letsencrypt/live/money.example.com/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/money.example.com/privkey.pem;

    location / {
        proxy_pass http://127.0.0.1:8130;
        proxy_set_header Host $host;
    }
}

server {
    listen 80;
    server_name money.example.com;
    return 301 https://$host$request_uri;
}
```

## 4. Cloudflare Tunnel

ポートを開けずに公開できます。`cloudflared` の設定で、`money.example.com` を `http://127.0.0.1:8130` に向けてください。

## 確かめ方

1. ゲームで `/web` を実行し、出てきたリンクが `https://` で始まることを確かめる
2. 開いて名前を確かめ、ログインする
3. ブラウザの開発者ツールで、クッキー `ballast_session` に `Secure` と `HttpOnly` が付いていることを確かめる

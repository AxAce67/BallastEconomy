# 複数台で使う（PostgreSQL + Redis）

複数の Paper サーバーで 1 つの経済を共有するときの手順です。お金・土地の売買・取引所・仕事の記録はすべて
PostgreSQL に置き、Redis は「変わったからすぐ読み直して」という合図だけに使います。

```
            Velocity（Ballast を入れる: Redis がないときの合図の中継）
           /         \
   Paper: lobby    Paper: survival   ...（どれにも Ballast）
           \         /
     PostgreSQL（本当のデータ）   Redis（合図だけ。落ちてもデータは消えない）
```

| 経路 | お金の移動が他のサーバーに届くまで |
|---|---|
| Redis | 約 10 ms |
| Velocity 経由（Redis なし） | 約 50 ms |
| どちらもなし（DB を見に行くだけ） | 最大 2 秒 |

## 1. PostgreSQL と Redis を用意する

サーバーと同じマシン（または同じデータセンター）に置くのがいちばん速く、簡単です。Docker なら:

```yaml
# compose.yml
services:
  postgres:
    image: postgres:17
    environment:
      POSTGRES_DB: ballast
      POSTGRES_USER: ballast
      POSTGRES_PASSWORD: ここに長いパスワード
    volumes: [ "./pgdata:/var/lib/postgresql/data" ]
    ports: [ "127.0.0.1:5432:5432" ]
    restart: unless-stopped
  redis:
    image: redis:7-alpine
    command: [ "redis-server", "--requirepass", "ここに別の長いパスワード" ]
    ports: [ "127.0.0.1:6379:6379" ]
    restart: unless-stopped
```

- ポートは `127.0.0.1` だけに開けます。別のマシンのサーバーから使うなら、ファイアウォールでそのサーバーの IP だけを許可してください。
- `pgdata` は定期的にバックアップしてください（例: 毎日 `pg_dump`）。Redis にはバックアップは要りません。

## 2. 各 Paper サーバーの config.yml

全サーバーで `storage` と `messaging` を同じにし、`server-name` だけ変えます。

```yaml
server-name: "survival"   # lobby, survival, ... サーバーごとに別の名前

storage:
  type: postgresql
  host: 127.0.0.1
  port: 0                  # 0 = 5432
  database: ballast
  user: ballast
  password: "ここに長いパスワード"
  pool-size: 4
  table-prefix: "ballast_"

messaging:
  type: auto               # Redis の host があれば Redis
  redis:
    host: 127.0.0.1
    port: 6379
    password: "ここに別の長いパスワード"
    channel: "ballast"
```

- 土地はサーバーごとに記録されます（どのサーバーの土地かを持っています）。土地の売買や一覧は全サーバー共通です。
- 全サーバーのタイムゾーン（OS の設定）を揃えてください。依頼・物価の指数・自動調整の「1 日」の区切りに使います。
- 自動調整（tuning）は 1 日 1 回、最初に気づいたサーバーだけが動かします。全サーバーで有効のままで構いません。
- Web ページは **1 台だけ** `web.enabled: true` にします。`web.url` は全サーバーで同じ値にしてください（`/web` のリンクに使われます）。

## 3. Velocity

Velocity にも Ballast（BallastEconomy-Velocity）を入れておくと、Redis が止まったときにプロキシ経由で合図が届きます。設定は要りません。

## 4. 確かめる

1. すべてのサーバーを起動し、ログに `is ready (server survival, postgresql)` と `Telling other servers about changes through Redis.` が出ることを確認します。
2. サーバー A のプレイヤーからサーバー B のプレイヤーへ `/pay` し、B にすぐ通知が出れば完了です。

## SQLite から移す

SQLite から PostgreSQL へデータを移す機能はまだありません。本番は最初から PostgreSQL で始めてください。

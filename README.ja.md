<div align="center">

<img src=".github/icon.png" width="96" height="96" alt="">

# Ballast Economy

経済・仕事・取引・土地をひとつにまとめ、バランスを自分で保つ Minecraft サーバー（Paper / Purpur）用プラグイン

[![build](https://img.shields.io/github/actions/workflow/status/AxAce67/BallastEconomy/ci.yml?branch=main&label=build)](https://github.com/AxAce67/BallastEconomy/actions/workflows/ci.yml) [![license](https://img.shields.io/github/license/AxAce67/BallastEconomy)](LICENSE)<br>
![Minecraft](https://img.shields.io/badge/Minecraft-1.21.8%2B-62B47A) ![server](https://img.shields.io/badge/server-Paper%20%7C%20Purpur%20%7C%20Velocity-1E88E5) ![Java](https://img.shields.io/badge/Java-21%2B-E76F00)

[English](README.md) | **日本語**

</div>

サーバーの経済をこれひとつで賄うプラグインです。お金、遊ぶとお金がもらえる仕事、取引所、オークション、買い注文、
チェストショップ、プレイヤー同士のトレード、買ったり貸したりできる土地があります。設定するのはいくつかの目標
（1 時間働くといくら稼げるか、土地はいくらか）だけで、ほかの値はそこから計算します。そのうえで、プレイヤーが実際に
いくら稼いでいるか、物価がどう動いているかを測り、管理者に知らせるか、自分で目標に戻します。

- **お金**: `/pay`、`/baltop`、すべての増減の記録、他のプラグイン向けの Vault 対応
- **仕事**: 13 種類（採掘・農業・釣り・建築・醸造など）、レベル、毎日と毎週の依頼、報酬イベント
- **取引**: 取引所（`/ah`）、オークション、買い注文、アイテムの受け取りボックス、チェストショップ、2 人で使うトレード画面
- **土地**: 金のシャベルで囲って買う、役割と細かい設定、毎週の税、土地の売買と区画の貸し出し、BlueMap への表示
- **バランスを自分で保つ**: 報酬・土地の値段・手数料を、目標に向けて毎日少しずつ動かせます。変更はすべて記録され、元に戻せます
- **Web ページ**: プレイヤーは所持金・履歴・取引所（購入・出品・取り下げ）・土地・依頼、管理者は調整の状況と物価指数
- **複数サーバー**: PostgreSQL か MySQL で経済をひとつにまとめ、Redis か Velocity で数十ミリ秒のうちに知らせを届けます
- **その他**: PlaceholderAPI、Discord 通知、死亡時にお金を失う設定（任意）、他の経済プラグインからの取り込み
- 英語と日本語に対応（プレイヤーごと）

## 動作環境

- Paper 1.21.8 以降、または Purpur などのフォーク。1.21.8 と 26.1.2 でボットを使って確かめ、26.3 と 26.4 で起動を確かめています。Spigot と Folia には対応していません
- Java 21 以降
- 任意: Vault または VaultUnlocked、PlaceholderAPI、BlueMap、MySQL / PostgreSQL、Redis、Velocity

## はじめかた

1. `BallastEconomy-Paper.jar` を `plugins/` に入れてサーバーを起動します。お金は SQLite に保存されるので、準備は要りません
2. `plugins/BallastEconomy/config.yml` で通貨と `balance.hourly-income`（レベル 1 で 1 時間働いたときの稼ぎ）を決めます。
   仕事の報酬、土地の値段と税、依頼の報酬はここから決まります
3. `/ballast reload`

他の経済プラグインを使っていたときは、`/ballast import <プラグイン>` で Vault 経由で取り込む内容を確かめ、
`/ballast import <プラグイン> confirm` で取り込みます。

## コマンド

| コマンド | 権限 | |
|---|---|---|
| `/balance [プレイヤー]`（`/bal`、`/money`） | `ballast.balance`（`.others`） | 所持金 |
| `/pay <プレイヤー> <金額>` | `ballast.pay` | 送金 |
| `/baltop` | `ballast.top` | お金持ちランキング |
| `/jobs`（`join`、`leave`、`quests`、`top`） | `ballast.jobs` | 仕事・レベル・依頼 |
| `/ah`（`sell <値段> [個数]`、`price`、`mine`） | `ballast.market` | 取引所 |
| `/auction`（`start <開始価格> [時間]`、`bid <番号> <金額>`、`mine`） | `ballast.market` | オークション |
| `/orders`（`place <値段> <個数>`、`mine`） | `ballast.market` | 買い注文 |
| `/mail` | `ballast.market` | 受け取りボックス |
| `/shop`（`create <値段> [個数] [sell\|buy]`、`remove`、`list`、`find`） | `ballast.shop` | チェストショップ |
| `/trade <プレイヤー>`（`accept`、`deny`） | `ballast.trade` | 対面トレード |
| `/land`（`claim`、`info`、`list`、`show`、`trust`、`ban`、`tax`、`sell`、`market`、`buy`、`plot`、`rent`、`abandon`） | `ballast.land` | 土地 |
| `/web`（`logout`） | `ballast.web` | Web ページのログイン用リンク |
| `/ballast give\|take\|set <プレイヤー> <金額>` | `ballast.admin` | 所持金を変える |
| `/ballast history <プレイヤー>` | `ballast.admin` | 誰の履歴でも見る |
| `/ballast tune`（`auto`、`fix`、`set`、`run`、`log`、`versions`、`rollback`、`money`） | `ballast.admin` | 経済を目標に保つ |
| `/ballast boost <倍率> <分> [仕事]`、`/ballast boost stop` | `ballast.admin` | 報酬イベント |
| `/ballast import [プラグイン] [confirm]` | `ballast.admin` | 他の経済プラグインから所持金を取り込む |
| `/ballast discord test`、`/ballast reload` | `ballast.admin` | |
| `/land admin`、`/land collect`、`/land bypass` | `ballast.land.admin` | 運営の区域、税の即時徴収、保護の無視 |

プレイヤー向けの権限は全員に、`ballast.admin` と `ballast.land.admin` はオペレーターに与えられます。
`ballast.death.keep` を持つプレイヤーは、死んでもお金を失いません（初期状態では誰も持っていません）。

## 経済のバランスを保つしくみ

報酬と値段は、目標から計算した値で始まります。Ballast は毎日、直近 14 日間について、それぞれの仕事が実際に
1 時間あたりいくら払っているか、土地の値段が収入に対してどれくらいか、取引所の物価がどれだけ上がっているか（物価指数）を測ります。
`/ballast tune` で、それぞれの値が目標からどれだけ離れているかを見られます。

- **手動（初期設定）**: 何も自動では変わりません。目標から 15% 以上離れると管理者に知らせます
- **`/ballast tune auto`**: 決まりに従って、報酬・土地の値段・手数料を毎日少しずつ（最大 5%、`config.yml` の範囲内で）動かします。
  物価が上がりすぎると手数料を上げ、出回るお金を減らします
- **`/ballast tune fix`** で止め、今の値を保ちます。変更はすべて版として残り、`/ballast tune versions` と
  `/ballast tune rollback <版>` で戻せます

## Web ページ

`web.enabled` をオンにします。プレイヤーはゲームで `/web` を実行し、出てきたリンクを開くだけで、パスワードはありません。
プレイヤーは所持金・履歴・取引所（購入、受け取りボックスからの出品、取り下げ）・土地・依頼を見られます。
管理者は、調整の状況と物価指数を見たり、調整の方式を切り替えたり、元に戻したりもできます。

Web ページは `127.0.0.1:8130` で待ち受けます。公開するときは、HTTPS のリバースプロキシを前に置いてください:
[docs/https.md](docs/https.md)

## 複数サーバー

すべてのサーバーで `storage` に同じ PostgreSQL（または MySQL）を設定し、それぞれに `server-name` を付け、
`messaging` に Redis のホストを書きます（または、プロキシに `BallastEconomy-Velocity.jar` を入れます）。
所持金・取引所・オークション・買い注文・受け取りボックス・仕事・土地が共有され、あるサーバーでの送金は約 50 ms で
別のサーバーに届きます。手順と確かめ方: [docs/multi-server.md](docs/multi-server.md)

## 連携

- **Vault / VaultUnlocked**: 他のプラグインが Ballast でお金を払ったり受け取ったりできます。記録には呼び出し元のプラグイン名が残ります
- **PlaceholderAPI**: `%ballast_balance%`、`%ballast_rank%`、`%ballast_top_1_name%`、仕事のレベルなど。メモリの値から答えるので、
  スコアボードに使っても負荷になりません。一覧: [docs/placeholders.md](docs/placeholders.md)
- **BlueMap**: 土地を地図に表示します
- **Discord**: 高額の送金や売買、オークション、土地の売買、報酬イベントを Webhook で投稿し、毎日の調整と物価の動きは
  管理者向けの別の Webhook に投稿します。`/ballast discord test` で設定を確かめられます

## 設定

設定はすべて [config.yml](paper/src/main/resources/config.yml) にあり、項目ごとに説明が付いています。仕事は
[jobs.yml](paper/src/main/resources/jobs.yml) です。メッセージを変えるときは、`plugins/BallastEconomy/lang/ja.properties`
（または `en`）を作り、変えたいキーだけを書いてください。

## 安全のために

- お金はデータベースに整数で保存し、増減はすべて記録と一緒にひとつのトランザクションで行います。2 台のサーバーが同時に
  同じ残高を使おうとしても、両方が成功することはありません
- 売りに出したアイテムは、売れるか戻るまでプラグインが預かります。持ち主がいないときは受け取りボックスに届くので、
  なくなったり増えたりしません
- 本物のサーバーで bot を使って試しています。上のコマンドすべてと、60 人が 2 台のサーバーで 1 分間に 17,745 回送金する
  負荷試験を行い、お金の合計は 1 円も変わりませんでした

## ビルド

```bash
./gradlew build      # jar は paper/build/libs と velocity/build/libs。ユニットテストも走ります
# PostgreSQL と MySQL でもユニットテストを走らせる:
BALLAST_TEST_POSTGRES=postgresql://user:pass@host:5432/db BALLAST_TEST_MYSQL=mysql://user:pass@host:3306/db ./gradlew build
```

本物のサーバーでの bot テストは [e2e/](e2e/README.md) にあります。設計とその理由: [docs/design.md](docs/design.md)

## ライセンス

[MIT](LICENSE)

<div align="center">

<img src=".github/icon.png" width="96" height="96" alt="">

# Ballast Economy

お金、仕事、取引、土地を追加し、物価のバランスを自動で保つ（Minecraft プラグイン、Paper / Purpur）

[![build](https://img.shields.io/github/actions/workflow/status/AxAce67/BallastEconomy/ci.yml?branch=main&label=build)](https://github.com/AxAce67/BallastEconomy/actions/workflows/ci.yml) [![release](https://img.shields.io/github/v/release/AxAce67/BallastEconomy?include_prereleases&label=release)](https://github.com/AxAce67/BallastEconomy/releases) [![license](https://img.shields.io/github/license/AxAce67/BallastEconomy)](LICENSE)<br>
![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1%2B-62B47A) ![server](https://img.shields.io/badge/server-Paper%20%7C%20Purpur%20%7C%20Velocity-1E88E5) ![Java](https://img.shields.io/badge/Java-21%2B-E76F00)

[English](README.md) | **日本語**

</div>

ダウンロード: [CraftShelf](https://shelf.aki.sh/p/ballast-economy) · [GitHub Releases](https://github.com/AxAce67/BallastEconomy/releases)

採掘で稼いだお金で、他のプレイヤーが出品した道具や、家を建てる土地を買えます。管理者が 1 時間あたりの目標収入を決めると、それをもとに仕事の報酬や地価を計算します。

<img src=".github/images/ja/market.jpg" width="100%" alt="取引所">

## できること

- `/pay` で送金でき、`/baltop` で所持金のランキングを見られます。お金の増減はすべて記録に残ります
- 採掘、農業、釣り、建築、醸造など 13 種類の仕事があり、遊ぶとお金がもらえます。レベルと、毎日・毎週の依頼もあります
- アイテムは、取引所（`/ah`）、オークション、買い注文、チェストショップで売り買いできます。2 人で品物を出し合うトレード画面もあります
- 土地は、金のシャベルで囲って買います。人に貸したり売ったりもでき、FeatherMap や BlueMap の地図にも出ます
- 報酬、土地の値段、手数料を、目標に近づくように毎日少しずつ動かせます。変えた記録が残り、元に戻せます
- 所持金、取引所、土地をブラウザで見られます。`/web` のリンクから入るので、パスワードは不要です
- いくつものサーバーで、同じお金と土地を使えます
- 他の経済プラグインから、所持金を引き継げます

## はじめ方

1. `BallastEconomy-Paper.jar` を `plugins/` に入れてサーバーを起動します。データベースの用意は不要です。
2. `plugins/BallastEconomy/config.yml` で、お金の単位と `balance.hourly-income`（レベル 1 の人が 1 時間働いて稼ぐ額）を決めます。
3. `/ballast reload` と打つと反映します。

他の経済プラグインを使っていたときは、`/ballast import <プラグイン>` で引き継ぐ内容を確かめ、最後に `confirm` を付けて実行します。

### 出品額の確認

`/ah sell 800` の 800 は、手に持った分の合計です。ダイヤ 8 個なら 1 個あたり 100 になります。`/ah mine` で価格と単価を確認できます。

![出品額の確認](docs/images/listing-ja.webp)

`/ah mine` で自分の出品をクリックすると、取り下げの確認画面が開きます。

![ダイヤを出品して取り下げの確認画面を開く](docs/images/sell-ja.gif)

### ダイヤを 4 個ずつ売る

ダイヤを手に持って在庫のチェストに照準を合わせ、`/shop create 100 4 sell` と打ちます。4 個まとめて 100 で売る店です。店主はしゃがんで右クリックすると、お客さんと同じ画面で値段を確かめられます。

撮影ではチェストに 32 個入れたので、8 回分の在庫があります。`/shop list` で自分の店を探せます。

<details>
<summary>実演を見る　ダイヤを 4 個ずつ売る</summary>

![在庫のチェストに価格を付け、購入画面で4個100円の表示を確認](docs/images/shop-ja.gif)

</details>

### 家を建てる前に税額を確かめる

金のシャベルで対角の 2 点を選ぶか、両端に立って `/land pos1`、`/land pos2` を順に実行します。`/land claim` で購入額と毎日の税を見てから、買うかどうかを決められます。

この区画は 16 × 17 ブロック。購入額は 1,329、税は 1 日 38 でした。金額はサーバーによって変わります。購入後は土地の中で `/land info` を開けます。

<details>
<summary>実演を見る　家を建てる前に税額を確かめる</summary>

![16 × 17 の土地の購入額と毎日の税を確認して購入](docs/images/land-ja.gif)

</details>

### ダイヤを売る方法を選ぶ

| 目的 | 開く画面 |
|---|---|
| 値段を決めて並べる | `/ah` で他の出品の単価を確認 |
| 欲しい人に競ってもらう | `/auction` でオークションを確認 |
| 今すぐ買いたい人を探す | `/orders` で買い注文を確認 |

## コマンドと権限

| コマンド | 権限 | 内容 |
|---|---|---|
| `/balance [プレイヤー]`（`/bal`、`/money`） | `ballast.balance`（`.others`） | 所持金 |
| `/pay <プレイヤー> <金額>` | `ballast.pay` | 送金 |
| `/baltop` | `ballast.top` | 所持金のランキング |
| `/jobs`（`join`、`leave`、`quests`、`top`） | `ballast.jobs` | 仕事、レベル、依頼 |
| `/ah`（`sell <値段> [個数]`、`price`、`mine`） | `ballast.market` | 取引所 |
| `/auction`（`start <開始価格> [時間]`、`bid <番号> <金額>`、`mine`） | `ballast.market` | オークション |
| `/orders`（`place <値段> <個数>`、`mine`） | `ballast.market` | 買い注文 |
| `/mail` | `ballast.market` | 受け取りボックス |
| `/shop`（`create <値段> [個数] [sell\|buy]`、`remove`、`map`、`list`、`find`） | `ballast.shop` | チェストショップ |
| `/trade <プレイヤー>`（`accept`、`deny`） | `ballast.trade` | 2 人でのトレード |
| `/land`（`claim`、`info`、`list`、`show`、`trust`、`ban`、`tax`、`sell`、`market`、`buy`、`plot`、`rent`、`abandon`） | `ballast.land` | 土地 |
| `/web`（`logout`） | `ballast.web` | Web ページのログイン用リンク |
| `/ballast help [分野]` | 誰でも | 使えるコマンドの一覧 |
| `/ballast give\|take\|set <プレイヤー> <金額>` | `ballast.admin` | 所持金を変える |
| `/ballast history <プレイヤー>` | `ballast.admin` | プレイヤーのお金の履歴を見る |
| `/ballast tune`（`auto`、`fix`、`set`、`run`、`log`、`versions`、`rollback`、`money`） | `ballast.admin` | 報酬や値段を調整する |
| `/ballast boost <倍率> <分> [仕事]`、`/ballast boost stop` | `ballast.admin` | 報酬を増やすイベント |
| `/ballast import [プラグイン] [confirm]` | `ballast.admin` | 他の経済プラグインから所持金を取り込む |
| `/ballast discord test`、`/ballast reload` | `ballast.admin` | Discord への通知を試す、設定を再読み込みする |
| `/land admin`、`/land collect`、`/land bypass` | `ballast.land.admin` | 運営の土地を作る、税をすぐに集める、保護を無視する |

プレイヤー向けの権限は全員に、`ballast.admin` と `ballast.land.admin` は OP にあります。
`ballast.death.keep` を持つプレイヤーは、死んでもお金を失いません（初期設定では誰にもありません）。

## 設定

設定はすべて [config.yml](paper/src/main/resources/config.yml) にあり、項目ごとに説明が付いています。仕事は
[jobs.yml](paper/src/main/resources/jobs.yml) です。メッセージを変えるときは、`plugins/BallastEconomy/lang/ja.properties`
（または `en`）を作り、変えたいキーだけを書いてください。

## 物価を保つ仕組み

報酬と値段は、最初に決めた目標から計算します。そのあとは毎日、直近 14 日間の記録から次の 3 つを測ります。

- それぞれの仕事で、実際に 1 時間にいくら稼げているか
- 土地の値段が、収入に対して高すぎないか
- 取引所の物価が、どれだけ上がっているか

目標からどれだけ離れているかは、`/ballast tune` で見られます。

初期設定では、自動では何も変えません。目標から 15% 以上離れると、管理者に知らせます。`/ballast tune auto` と打つと、報酬、土地の値段、
手数料を毎日少しずつ動かします。1 日に動かすのは最大 5% で、`config.yml` に書いた範囲は超えません。物価が上がりすぎたときは、手数料を
上げて、出回るお金を減らします。

止めるときは `/ballast tune fix` です。値はそのまま残ります。変えた記録は `/ballast tune versions` で見られ、
`/ballast tune rollback <版>` で戻せます。

## Web ページ

設定の `web.enabled` をオンにすると使えます。プレイヤーは、ゲームで `/web` と打って、出てきたリンクを開くだけです。

ページでは、所持金とその履歴、土地、依頼を見られます。取引所での購入、出品、取り下げもできます。出品できるのは、受け取りボックスに
あるアイテムです。管理者には、物価の状況と、調整の切り替えや取り消しも出ます。

最初は、サーバーと同じパソコンからしか開けません（`127.0.0.1:8130`）。プレイヤーに公開するときは、HTTPS のリバースプロキシを前に置いて
ください。手順は [docs/https.md](docs/https.md) にあります。

## 複数のサーバー

所持金、取引所、オークション、買い注文、受け取りボックス、仕事、土地を、いくつものサーバーで共有できます。あるサーバーで送金すると、
約 50 ミリ秒で他のサーバーに届きます。

1. すべてのサーバーの `storage` に、同じ PostgreSQL（または MySQL）を設定します。
2. サーバーごとに、違う `server-name` を付けます。
3. `messaging` に Redis のホストを書きます。Redis の代わりに、プロキシに `BallastEconomy-Velocity.jar` を入れてもかまいません。

詳しい手順と確かめ方は [docs/multi-server.md](docs/multi-server.md) にあります。

## 他のプラグインとの連携

- **Vault、VaultUnlocked**: 他のプラグインから、Ballast のお金を払ったり受け取ったりできます。どのプラグインが動かしたかも記録に残ります
- **PlaceholderAPI**: 所持金（`%ballast_balance%`）、順位（`%ballast_rank%`）、仕事のレベルなどを出せます。スコアボードに使っても重くなりません。
  一覧は [docs/placeholders.md](docs/placeholders.md) にあります
- **FeatherMap、BlueMap**: 土地と、店主が選んだチェストショップを地図に表示します。店主は `/shop map` で出すかどうかを決めます。
  設定の `shops.map` を `false` にすると、サーバー全体でお店を出さなくなります
- **Discord**: 高額の送金や売買、オークション、土地の売買、報酬のイベントを知らせます。毎日の調整と物価の動きは、管理者用の別のチャンネルに
  送れます

## お金とアイテムを守る仕組み

- お金の増減は、必ず記録と一緒にデータベースに書きます。2 台のサーバーが同時に同じお金を使おうとしても、片方しか成功しません
- 売りに出したアイテムは、売れるか戻すまでプラグインが預かります。持ち主がいないときは受け取りボックスに届くので、なくなったり
  増えたりしません
- 本物のサーバーとボットで、上のコマンドをすべて試しています。60 人が 2 台のサーバーで 1 分間に 17,745 回送金する試験でも、お金の合計は
  変わりませんでした

## 動作環境

- Paper 1.21.1 以降、または Purpur などの派生版。Spigot と Folia では動きません
- 値段などの入力画面が出るのは 1.21.7 以降です。それより古い版ではチェストのメニューになり、値段や名前はチャットで入力します（他の人には見えません）
- Java 21 以降
- 連携できるもの（なくても動きます）: Vault / VaultUnlocked（他のプラグインとお金をやりとりする）、PlaceholderAPI、FeatherMap、BlueMap、MySQL / PostgreSQL、Redis、Velocity
- メッセージは日本語と英語。プレイヤーごとに切り替わります
- Web ページ、Discord への通知、取引所の検索で使う日本語のアイテム名を、Mojang からダウンロードします（約 1 MB、Minecraft のバージョンごとに 1 回）。止めるには `market.japanese-names: false` にします
- サーバーのバージョンや人数などの統計を、匿名で [bStats](https://bstats.org) に送ります。止めるには `plugins/bStats/config.yml` で `enabled: false` にします（Velocity では `config.txt` で `enabled=false`）
- 新しい版があるかを、1 日 2 回 [CraftShelf](https://shelf.aki.sh) に問い合わせます。送るのは、このプラグインと Minecraft のバージョンだけです。止めるには `config.yml` で `update-check: false` にします

## ビルド

```bash
./gradlew build      # jar は paper/build/libs と velocity/build/libs。ユニットテストも走ります
# PostgreSQL と MySQL でもユニットテストを走らせる:
BALLAST_TEST_POSTGRES=postgresql://user:pass@host:5432/db BALLAST_TEST_MYSQL=mysql://user:pass@host:3306/db ./gradlew build
```

本物のサーバーでの bot テストは [e2e/](e2e/README.md) にあります。設計とその理由: [docs/design.md](docs/design.md)

## ライセンス

[MIT](LICENSE)

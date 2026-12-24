お金、仕事、取引、土地を、このプラグイン 1 つでまかなえます。

決めるのは「1 時間働いたらいくら稼げるか」のような目標だけです。仕事の報酬や土地の値段は、そこから計算します。始めたあとは、プレイヤーが実際に稼いだ額と物価を毎日測り、目標から離れたら知らせます。自動で直すこともできます。

## 遊び方

### 仕事でかせぐ

![仕事のメニュー](https://shelf.aki.sh/media/5c993136f72a310523d193716ae37af5231b08b530687736b007ee143245ae24)

採掘、農業、釣り、建築、醸造など 13 種類の仕事があり、遊ぶとお金がもらえます。レベルと、毎日・毎週の依頼もあります。

### 売り買いする

![オークション](https://shelf.aki.sh/media/f141ffc75f65b4d0f5db1621501ca8ce24092951ee5f1b35ca261bfeacd5f483)

アイテムは、取引所（`/ah`）、オークション、買い注文で売り買いできます。2 人で品物を出し合うトレード画面もあります。

### チェストショップを開く

![チェストショップ](https://shelf.aki.sh/media/b4dc785355e21f1dbdbbdee50a82e201f94401175fdb6236246c31cd78c0f4d2)

チェストを使って、自分の店を開けます。店で売ることも、買い取ることもできます。

### 値段の動きを見る

![値段の動き](https://shelf.aki.sh/media/2a9ad015525192bc23852d2eabd70b82cb27e779bc57d41205132fe0b8803895)

取引所では、アイテムの値段がどう動いてきたかを見られます。

### 土地を買う

![土地のメニュー](https://shelf.aki.sh/media/174884fcb64e5a854fefaf90e50b4de4f637e1cc19c6502f7a87e9afc1f452aa)

土地は、金のシャベルで囲って買います。人に貸したり売ったりもでき、FeatherMap や BlueMap の地図にも出ます。

## できること

### お金

- `/pay` で送金でき、`/baltop` で所持金のランキングを見られます
- お金の増減は、すべて記録に残ります

### 物価の調整

- 報酬、土地の値段、手数料を、目標に近づくように毎日少しずつ動かせます
- 変えた記録が残り、元に戻せます

### ブラウザで見る

- 所持金、取引所、土地を見られます
- `/web` のリンクから入るので、パスワードは不要です

### サーバーを増やす、乗り換える

- いくつものサーバーで、同じお金と土地を使えます
- 他の経済プラグインから、所持金を引き継げます

## はじめ方

1. `BallastEconomy-Paper.jar` を `plugins/` に入れてサーバーを起動します。データベースの用意は不要です。
2. `plugins/BallastEconomy/config.yml` で、お金の単位と `balance.hourly-income`（レベル 1 の人が 1 時間働いて稼ぐ額）を決めます。
3. `/ballast reload` と打つと反映します。

他の経済プラグインを使っていたときは、`/ballast import <プラグイン>` で引き継ぐ内容を確かめ、最後に `confirm` を付けて実行します。

## コマンド

| コマンド | 内容 |
|---|---|
| `/balance`、`/pay`、`/baltop` | 所持金、送金、ランキング |
| `/jobs` | 仕事と依頼 |
| `/ah`、`/auction`、`/orders` | 取引所、オークション、買い注文 |
| `/mail` | 届いたアイテムを受け取る |
| `/shop`、`/trade <プレイヤー>` | チェストショップ、2 人でのトレード |
| `/land` | 土地 |
| `/web` | Web ページのリンク |
| `/ballast help` | 使えるコマンドの一覧 |
| `/ballast` | 所持金の変更、物価の調整など（管理者） |

細かいコマンド、権限、設定は [README](https://github.com/AxAce67/BallastEconomy/blob/main/README.ja.md) にあります。

## 動作環境

- Paper 1.21.1 以降、または Purpur などの派生版。Spigot と Folia では動きません
- 値段などの入力画面が出るのは 1.21.7 以降です。それより古い版ではチェストのメニューになり、値段や名前はチャットで入力します（他の人には見えません）
- Java 21 以降
- 連携できるもの（なくても動きます）: Vault / VaultUnlocked（他のプラグインとお金をやりとりする）、PlaceholderAPI、FeatherMap、BlueMap、MySQL / PostgreSQL、Redis、Velocity
- メッセージは日本語と英語。プレイヤーごとに切り替わります

### 外部との通信

- Web ページ、Discord への通知、取引所の検索で使う日本語のアイテム名を、Mojang からダウンロードします（約 1 MB、Minecraft のバージョンごとに 1 回）。止めるには `market.japanese-names: false` にします
- サーバーのバージョンや人数などの統計を、匿名で [bStats](https://bstats.org) に送ります。止めるには `plugins/bStats/config.yml` で `enabled: false` にします（Velocity では `config.txt` で `enabled=false`）

ベータ版です。おかしなところがあれば、[GitHub](https://github.com/AxAce67/BallastEconomy/issues) で教えてください。

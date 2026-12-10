# プレースホルダー（PlaceholderAPI）

PlaceholderAPI が入っていれば自動で使えます（追加の expansion のダウンロードは不要）。

| プレースホルダー | 例 | 中身 |
|---|---|---|
| `%ballast_balance%` | ¥12,345 | 所持金 |
| `%ballast_balance_short%` | ¥12.3k | 所持金（短く） |
| `%ballast_balance_raw%` | 12345 | 所持金（数字だけ） |
| `%ballast_rank%` | 3 | 所持金ランキングの順位 |
| `%ballast_top_<1-10>_name%` | Alice | ランキングの n 位の名前（いなければ `-`） |
| `%ballast_top_<1-10>_balance%` / `_balance_short` | ¥1.2M | n 位の所持金 |
| `%ballast_jobs%` | 採掘, 農業 | 就いている仕事 |
| `%ballast_job_<仕事>_level%` | 12 | 仕事のレベル（就いていなければ 0） |
| `%ballast_job_<仕事>_progress%` | 45 | 次のレベルまでの進み具合（0〜100） |
| `%ballast_quests_done%` / `%ballast_quests_total%` | 1 / 3 | 今日の依頼 |
| `%ballast_land_count%` | 2 | 持っている土地の数（このサーバー） |
| `%ballast_mail%` | 4 | 受け取りボックスの件数 |
| `%ballast_listings%` | 2 | 取引所に出している数 |
| `%ballast_boost%` | ×2 | 開催中の報酬イベントの倍率（なければ空） |
| `%ballast_currency%` / `%ballast_symbol%` | 円 / ¥ | 通貨の名前と記号 |

- スコアボードから何度呼ばれても DB は読みません。所持金と仕事はメモリの値、順位・ランキング・受け取りボックス・出品数は 30 秒ごと（とログイン時）に更新します。
- 所持金はこのサーバーにいるプレイヤーの分だけ出ます（他のサーバーやオフラインの人は 0）。

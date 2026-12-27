# 高速SA・JCTナビ

高速道路走行中に、次に来るSA/PA・JCTと路線名の切り替わり（首都高のC2→5号線など）を
Android Autoの車載画面で把握するためのアプリです。ナビ自体はYahoo!カーナビが担当し、
地点をタップするとその地点を目的地としてナビアプリへ渡します。

現在の版（v0.11）は、サンプル経路2本（首都高C2→関越道、東名→新東名）について
現在地から先のSA/PA・JCTを距離順に表示します。

- スマホ側: 経路選択、地点一覧（現在地からの直線距離）、交通情報の公式ページへのリンク
- 車載側: 現在地から先の地点一覧（種別アイコン・タイトルに残り距離・施設表示は優先4件）、タップでナビへ受け渡し。行アイコン生成は `tools/make-row-icons.py`
- 施設表示: OSMとOverture Maps Placesの合算で、登録がある分のみ肯定的に表示（表示なし≠施設なし）。生成は `tools/gen-facilities.py`
- 地点座標・施設情報: © OpenStreetMap contributors (ODbL) / Overture Maps Foundation (CDLA Permissive 2.0・Apache 2.0・CC0-1.0)。ライセンス文はアプリ内「データ出典とライセンス」に同梱

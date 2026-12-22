# 高速SA・JCTナビ

高速道路走行中に、次に来るSA/PA・JCTと路線名の切り替わり（首都高のC2→5号線など）を
Android Autoの車載画面で把握するためのアプリです。ナビ自体はYahoo!カーナビが担当し、
地点をタップするとその地点を目的地としてナビアプリへ渡します。

現在の版は v0.8（versionCode 8）、Play内部テスト配布中。

- スマホ側: 経路選択、地点一覧（現在地からの直線距離）、交通情報の公式ページへのリンク
- 車載側: 路線名の並びと地点一覧（種別・路線名・距離）、タップでナビへ受け渡し
- 地点座標: © OpenStreetMap contributors (ODbL)

## 再現手順

- 前提: JDK 17、Android SDK（build-tools 36系）、bundletool（AAB作成時）
- 依存取得: `python3 tools/fetch-deps.py`（Car App Library等のAAR/JARを `libs/` へ取得。`libs/deps.txt` が版数一覧。バイナリ自体はリポジトリに含めない）
- アイコン生成: `python3 tools/make-icons.py`（launcher PNGは生成物として含めない）
- テスト: `tests/run-tests.sh`
- ビルド: `build-manual.sh`（APK）／`build-aab.sh`（AAB）。署名は統一鍵（Playアップロード鍵）を使う。鍵本体・パスワードはリポジトリに含めない。保管場所は1Password「自作アプリ鍵」一式、台帳は別途管理。再発行は不可（Playアップロード鍵のリセットはPlay Consoleから申請可能だが、端末内データ継承に影響するため原則保管鍵を使う）
- 配布: Play内部テスト。アップロードは play-publisher（別リポジトリ）経由、またはPlay Console手動
- OSMデータ抽出: `osm/scripts/`（Geofabrik Japan PBFが入力、pyosmium使用）。PBF（約2.5GB）と抽出JSON（約143MB）は含めない。手順・結果は `osm/osm-extraction-report.md`
- 診断レポート送信: app-reports基盤（別リポジトリ）へFirestore送信

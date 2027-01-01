# 릴리스 절차

## 버전
- `app/build.gradle.kts`의 `versionName`과 태그(`vX.Y.Z`)가 같아야 합니다. 릴리스 워크플로가 확인합니다.
- `versionCode`는 릴리스마다 1씩 올립니다(Play가 같은 값을 거부).
- `CHANGELOG.md`에 `## vX.Y.Z - YYYY-MM-DD` 절을 먼저 씁니다. 그 절이 GitHub 릴리스 노트가 됩니다.
- Play 출시 노트는 `fastlane/metadata/android/{ko-KR,en-US}/changelogs/<versionCode>.txt`(500자 이하, '~했습니다' 투)입니다.

## 서명 키
| 채널 | 파일(로컬, git 제외) | 환경 변수 접두사 |
|---|---|---|
| Play 업로드 키 | `.keystore/caduceus-play-upload.p12`, `.keystore/play-release-signing.properties` | `CADUCEUS_PLAY_` |
| GitHub APK 키 | `.keystore/caduceus-github-release.p12`, `.keystore/github-release-signing.properties` | `CADUCEUS_GITHUB_` |

- 백업: `G:\내 드라이브\모바일 앱 개발\Caduceus\릴리즈 키스토어\` (키스토어와 properties 함께).
- 인증서 SHA-256 지문은 `.github/workflows/android.yml`의 `Verify release signing certificates` 단계에 적혀 있어, 시크릿이 바뀌면 릴리스가 멈춥니다. GitHub APK 지문은 `app/build.gradle.kts`의 `UPDATE_SIGNER_SHA256`에도 있습니다(업데이터가 설치본 서명과 비교). 키를 바꾸면 둘을 함께 고칩니다. 에뮬레이터에서 디버그 키로 업데이트를 시험할 때는 `-Pcaduceus.updateSignerSha256=<디버그 키 SHA-256>`으로 빌드합니다.
- CI 시크릿: `CADUCEUS_PLAY_KEYSTORE_BASE64`, `CADUCEUS_PLAY_STORE_PASSWORD`, `CADUCEUS_PLAY_KEY_ALIAS`, `CADUCEUS_PLAY_KEY_PASSWORD`, 그리고 `CADUCEUS_GITHUB_*` 같은 네 개.

## GitHub 릴리스
1. 버전·CHANGELOG·출시 노트를 커밋하고 main에 올립니다.
2. `git tag vX.Y.Z && git push origin vX.Y.Z`
3. 워크플로가 테스트 → 서명 빌드 → 지문 확인 → 릴리스(APK, R8 매핑, `caduceus-link.py`, `update.json`)를 만들고, Play용 AAB를 아티팩트로 올립니다.
   - `update.json`은 GitHub 빌드의 앱 내 업데이터가 읽습니다(`tools/update_manifest.py`, D-012). 이미 설치된 앱이 읽는 공개 계약이라 형식을 바꾸지 않습니다. 앱이 APK 주소를 `v<versionName>` 태그로 만들므로 태그와 `versionName`이 같아야 합니다(워크플로가 확인).

## Play (비공개 테스트 alpha)
전역 스킬 `play-publish`로 올립니다. Chrome으로 Play Console을 조작하지 않습니다.

```powershell
gh run download <run-id> -n caduceus-play-aab -D dist
pwsh ~/.claude/skills/play-publish/play-publish.ps1 -PackageName com.jeiel85.caduceus -ShowTracks
pwsh ~/.claude/skills/play-publish/play-publish.ps1 -PackageName com.jeiel85.caduceus -AabPath dist/app-play-release.aab `
  -Track alpha -VersionName X.Y.Z -NotesKoFile fastlane/metadata/android/ko-KR/changelogs/<code>.txt `
  -NotesEnFile fastlane/metadata/android/en-US/changelogs/<code>.txt -DryRun
# 확인 후 -DryRun을 빼고 다시 실행
```

- 처음 한 번은 Play Console에서 앱 만들기, 서비스 계정 권한 부여, 스토어 등록정보·데이터 보안·콘텐츠 등급, 테스터 목록이 필요합니다(API로 안 됨).
- 한 번도 게시하지 않은 앱은 `-Status draft`로 올리고 콘솔에서 검토를 제출합니다.

## 로컬 확인
```powershell
./gradlew testGithubDebugUnitTest testPlayDebugUnitTest assembleGithubRelease bundlePlayRelease
```
UI는 `tools/fake-hermes`와 에뮬레이터로 확인합니다(README).

- **배포 전에는 릴리스(R8) 빌드를 한 번 실행해 봅니다.** 디버그 빌드는 코드를 줄이지 않아, R8이 리플렉션으로만 쓰는 생성자를 지운 문제가 드러나지 않습니다(v0.2.1 GitHub·v0.3.0 Play가 시작하자마자 꺼짐). 로컬 서명 빌드를 설치하거나, 서명 안 된 빌드를 디버그 키로 서명해 설치합니다(`apksigner sign --ks ~/.android/debug.keystore …`).
- PR마다 CI의 "Upgrade on a device"(`.github/workflows/upgrade.yml`)가 이 일을 대신합니다. R8 릴리스 빌드를 마지막으로 배포한 APK 위에 덮어 깔고, 저장된 서버와 주제가 남는지, 승인을 읽고 답할 수 있는지를 `tools/fake-hermes`로 눌러 봅니다(`tools/device/upgrade_check.py`). 두 APK는 그때 만든 임시 키로 서명하므로 릴리스 키는 쓰지 않습니다. 화면 그림과 로그는 산출물 `device-check`에 있습니다.
- CI는 릴리스 빌드의 R8 매핑에서 그런 생성자가 남았는지 `tools/check_r8_keep.py`로 확인합니다. 리플렉션으로 만드는 클래스를 새로 넣으면(WorkManager 워커, Room 데이터베이스 등) 그 목록에 더합니다.

## 그림 다시 만들기
화면이 바뀌면 릴리스 전에 다시 만듭니다(기기가 필요 없음, 그림 속 대화와 서버는 `screens/Scenes.kt`에 지어 둔 것).

```powershell
./gradlew testGithubDebugUnitTest --tests '*ScreensTest' '-Pshots=home,approval,chat-writing,bots,tasks,cron,usage,connect' '-Plooks=store,storeday,storeen,storeenday'
python tools/staff/stills.py app/build/stills 2.625   # 위 명령보다 먼저: 선명한 지팡이
python tools/store/make.py                            # 스토어 스크린샷과 그래픽 이미지
python tools/store/make.py --web; python tools/site/make.py   # 소개 페이지
```

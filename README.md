# FreeWorld TFT

전략적 팀 전투(TFT) 모바일용 **오버레이 앱**입니다. 게임 화면 위에 작은 버블이 떠 있고, 누르면 라이엇 통계 기준 메타 조합·배치·아이템·증강 정보를 바로 볼 수 있습니다.

**📥 설치: [FreeWorldTFT.apk 받기](https://github.com/freeworldtft/freeworld-tft/releases/latest/download/FreeWorldTFT.apk)** (휴대폰에서 누르면 바로 받아집니다)

- 안드로이드 전용 (다른 앱 위에 표시 권한 사용)
- 가벼움: 데이터를 앱 안에 저장해 두고 보는 방식이라 게임 중 통신이 없습니다
- 자동 업데이트: 매일 자정(한국 시간) 이 저장소에서 데이터를 새로 만들고, 앱을 켤 때 새 데이터가 있으면 받아 갑니다
- 개인 프로젝트이며 Riot Games와 관계가 없습니다

## 데이터

| 위치 | 내용 |
| --- | --- |
| `data` 브랜치 | 앱이 받아 가는 최신 데이터 하나 (매일 덮어씀) |
| Releases (`data-날짜`) | 날짜별 보관본 (data.json + 아이콘 전체) |

## 직접 만들기

```
node tools/collect.mjs     # 데이터 수집
powershell -File tools/build.ps1   # APK 빌드 (JDK 17, Android SDK 필요)
```

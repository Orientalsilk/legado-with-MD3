# Fork Release 与签名迁移说明

- 本仓库（`Orientalsilk/legado-with-MD3`）的应用内更新地址指向本 fork 的 GitHub Releases，不再查询上游 `HapeLee/legado-with-MD3`。
- 本 fork 发布的个人正式包使用本地 `keys/legado-personal.jks` 签名，与上游官方包签名不一致：
  - 已安装上游官方版的设备无法直接覆盖安装本 fork 包，需先卸载官方版（会清除应用私有数据，请先备份）。
  - 从此时起本 fork 的版本升级必须使用同一把个人签名密钥，否则同样无法覆盖安装。
- 历史审计文档 `docs/http-tts-compatibility-audit-2026-10-17.md` 保留上游 `HapeLee/legado-with-MD3` 链接，用于还原当时的审计上下文。
- `retrace-log.yml` 下载历史 mapping 时优先查本 fork，找不到再回退上游仓库。

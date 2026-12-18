# Spec 0323 — YPJ-554 剪贴板通用名重写为可读名

> 来源:513/500 手测——粘贴截图文件名一律 `image.png`(浏览器剪贴板默认),展示与下载分不清。方案用户拍板:`截图-<时间戳>-<短码>.<ext>`(否决裸 UUID:不可读不可排序)。

## 0. 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | 无新端点;`register` 响应的 `filename`/`uploadUrl` 里的名字对通用名输入发生变化 |
| 数据面 | 无迁移;`objectKey` 结构不变(`attachments/<objectId>/<name>`,目录本就唯一);存量行不动 |
| 视图 | 评论缩略图 alt、附件区列表、下载文件名对粘贴截图变为可读名 |
| 可观测面 | 无 |
| 反向操作 | revert 即回退;已改名行不追溯 |

## 1. 需求(范围/非目标)

- **范围内**:后端 `register` 单点重写——仅当文件名为剪贴板通用名(`image.png` / `image.jpg` / `image.jpeg` / `image.gif` / `image.webp`,大小写不敏感)时改为 `截图-yyyyMMdd-HHmmss-<objectId 前 4 位>.<原扩展名>`;短码防同秒连贴冲突。
- **非目标**:非通用名的真实文件名一个字不动;前端改动;存量 image.png 行清洗;File/blob 无名输入的特殊分支(浏览器总有默认名,实测口径内不做)。

## 2. 详细设计

| 文件 | 改动 |
| --- | --- |
| `AttachmentService.kt` | `register` 内:通用名判定(set + equalsIgnoreCase)→ `objectId` 生成提前到命名前 → 重写 `name`;时间戳 `yyyyMMdd-HHmmss`(命名用途,非截止/超时/审计,不注 Clock) |
| `AttachmentServiceUnitTest.kt` | +3 例:通用名重写(regex 断言,不钉时刻)、真名不动、两次同秒重写短码不同 |

否决的备选:前端重写(两处粘贴/点选都要改,后端单点覆盖所有客户端)——否决;存 raw 名加别名列——过度设计——否决。

## 3. 手工测试用例

- [ ] dev 3001 评论框粘贴截图 → 草稿 chip 与落库名 = `截图-…-….png`(regex),连贴 2 张名不同;上传真名文件(`报告.pdf`)名不变

## 4. As-built

(完工后补)

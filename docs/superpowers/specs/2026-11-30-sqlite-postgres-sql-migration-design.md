# SQLite 到 PostgreSQL 的 SQL 文件迁移设计

> **状态：已取消，不执行。** 当前决定是不迁移 SQLite 旧业务数据；本文只保留为此前讨论记录。不得按本文导出或导入任何 QA/正式数据。若将来重新启动迁移，需先重新确认目标、范围和授权。

## 意图

为现有 CloudMeet SQLite 数据生成一份可审阅、可留档、可在 PostgreSQL 执行的静态 SQL 文件，供隔离环境演练并在之后经单独审批用于迁移。选用此方案是因为用户明确选择直接 SQL 脚本；不采用 Java 命令或 Python 迁移器。

## 目标

- 保持 SQLite 源数据库不变；迁移脚本只包含 PostgreSQL 兼容的数据写入，不建表、不改 schema。
- 当前 SQLite 源库只包含 `meeting`，因此本次仅迁移 `meeting` 数据；其他六张业务表由既有 PostgreSQL Flyway schema 创建并保持为空。
- 将迁移前已有会议标记为 `ownership_source='LEGACY_MIGRATION'`，并归属给迁移目标库中唯一已批准管理员；不把迁移归属误报为真实创建者。
- 遇到目标非空/重复、源数据不符合约束或迁移前置条件不满足时停止，不覆盖或删除目标数据。
- 在同一 PostgreSQL 事务中执行导入与记录迁移批次；提供逐表行数和关键字段核验结果，便于确认提交或回滚。
- 只在显式指定的本地隔离数据库进行生成和演练；不连接生产、不切换应用数据库、不部署或发布。

## 非目标

- 不自动发现或连接服务器上的 SQLite/PostgreSQL，不在 API 启动时导入。
- 不迁移 banner/logo 文件系统内容；文件目录及其备份、mount 另行处理。
- 不删除 SQLite 源库，不处理写入冻结、生产切换或回滚期间的双向同步。
- 不实现通用 ETL 框架，也不增加 Java/Python 导入程序。

## 方案

1. **SQLite CLI 导出后生成静态 PostgreSQL INSERT 文件（选择）**：针对每张表导出有序 INSERT 语句，按 PostgreSQL schema 显式列清单映射类型，并生成检查、数据写入、批次标记和核验 SQL。可在执行前审阅确切将写入的记录；导出文件可能较大，但本项目数据量适合先以文件迁移。
2. PostgreSQL 读取 CSV 再用 SQL 装载：需要额外文件、CSV 编码/转义处理和类型转换，不符合用户希望直接使用 SQL 文件的偏好。
3. Java/Python 迁移器：能更方便地处理映射与报告，但用户已明确不选择程序型迁移工具。

## 约束与实现决定（最小方案）

- 交付一个可审阅的静态 PostgreSQL `.sql` 文件及最小生成/使用说明；不增加 Java/Python 迁移器、通用 ETL 或批次账本。
- 执行前由操作者暂停 SQLite 写入并显式指定 SQLite 输入文件、隔离 PostgreSQL 目标和已批准管理员 UUID；数据库凭据不得写入生成的 SQL 文件。
- PostgreSQL SQL 使用显式列清单并在单个事务中导入。目标七张业务表必须为空；本次只向 `meeting` 写入，其他表不生成 INSERT。重复执行因目标非空而失败，不提供自动重试语义。
- 生成阶段校验 SQLite 值可映射到目标 schema；会议 ID 等不符合目标类型、非法时间或缺少时区的值一律拒绝，不猜测或静默修正。
- 所有旧会议的目标 `creator_id` 使用显式指定且已批准的管理员 UUID，`ownership_source` 为 `LEGACY_MIGRATION`；新增账号/会话/管理员审计数据不从旧库导入。
- 导入 SQL 在目标端验证管理员存在且状态为 `APPROVED`，验证七张目标业务表均为空；任何失败均回滚。
- 使用仅有 `meeting` 的 SQLite fixture 和包含七张目标业务表的 disposable PostgreSQL 验证 Unicode/引号/NULL、时区时间、目标非空、无效数据、事务回滚及迁移表行数核验。
- 生产执行仍需独立审批、备份、写入冻结、核验报告及回滚决定；本任务不执行这些操作。

## 映射边界

- 按当前 SQLite `meeting` schema 和 PostgreSQL Flyway `meeting` schema 完成逐列映射；SQL 中记录时间使用 PostgreSQL `TIMESTAMPTZ`。其他目标业务表只要求存在且为空，不读取源表或写入这些目标表。
- 源库中管理员以外的账号、业务登录会话及审计数据不导入；迁移管理员 UUID 必须显式提供并由 SQL 校验。
- 使用说明记录源库写入冻结、目标库为空、指定管理员、执行单一 SQL 文件、核对逐表计数及失败后从干净隔离目标重来。

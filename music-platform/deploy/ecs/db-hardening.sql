-- 奇妙音乐屋 · 生产数据库最小权限模板（2026-12-23）
-- !!! 不要把真实密码写入本文件；由 DBA 在服务器上以安全方式替换/执行 !!!
-- 生产现有应用账号：'music'@'127.0.0.1'（当前 GRANT ALL PRIVILEGES ON music_db.*）
-- 目标：应用只 DML；迁移用单独账号；root 只做应急 DBA。
-- 执行前：mysqldump 备份 music_db；确认账号 host（127.0.0.1）与当前连接来源。

-- 1) 业务账号只保留 DML
--    先查看原授权：
--    SHOW GRANTS FOR 'music'@'127.0.0.1';
REVOKE ALL PRIVILEGES ON music_db.* FROM 'music'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON music_db.* TO 'music'@'127.0.0.1';

-- 2) 可选：建立专用迁移账号（密码由 DBA 现场生成，不提交仓库）
-- CREATE USER 'music_migrator'@'127.0.0.1' IDENTIFIED BY '<STRONG_PASSWORD_GENERATED_ON_SERVER>';
-- GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, DROP, INDEX, REFERENCES,
--       CREATE VIEW, SHOW VIEW, CREATE ROUTINE, ALTER ROUTINE, EXECUTE, TRIGGER,
--       EVENT, CREATE TEMPORARY TABLES, LOCK TABLES
--   ON music_db.* TO 'music_migrator'@'127.0.0.1';

FLUSH PRIVILEGES;

-- 验证：
-- SHOW GRANTS FOR 'music'@'127.0.0.1';
-- 预期只有 USAGE + SELECT, INSERT, UPDATE, DELETE ON music_db.*

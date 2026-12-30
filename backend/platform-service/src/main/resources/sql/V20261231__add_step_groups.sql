-- 步骤组资产库（项目级可复用步骤片段，照 login_methods 模式）+ 版本快照
-- steps：有序步骤 JSON 数组（可含嵌套 group/ref）；params：入参声明 JSON；outputs：出参映射 JSON。
-- ref 步活引用资产，执行时编译期递归内联展开最新版；每次保存自动生成版本快照可回滚。
CREATE TABLE IF NOT EXISTS step_group (
    id          VARCHAR(64)  NOT NULL COMMENT '步骤组资产ID',
    project_id  VARCHAR(64)  NOT NULL COMMENT '所属项目ID',
    name        VARCHAR(128) NOT NULL COMMENT '资产名称',
    description VARCHAR(512) NULL COMMENT '资产描述',
    steps       LONGTEXT     NULL COMMENT '有序步骤JSON数组（可含嵌套group/ref）',
    params      TEXT         NULL COMMENT '入参声明JSON数组 [{name,type,def,required}]',
    outputs     TEXT         NULL COMMENT '出参映射JSON数组 [{name,from}]',
    version     INT          NOT NULL DEFAULT 1 COMMENT '当前版本号',
    created_by  BIGINT       NULL COMMENT '创建人用户ID',
    updated_by  BIGINT       NULL COMMENT '更新人用户ID',
    created_at  DATETIME     NULL COMMENT '创建时间',
    updated_at  DATETIME     NULL COMMENT '更新时间',
    deleted     TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除标志',
    PRIMARY KEY (id),
    KEY idx_step_group_project (project_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='步骤组资产（项目级可复用步骤片段）';

CREATE TABLE IF NOT EXISTS step_group_version (
    id          VARCHAR(64)  NOT NULL COMMENT '版本快照ID',
    group_id    VARCHAR(64)  NOT NULL COMMENT '步骤组资产ID',
    version     INT          NOT NULL COMMENT '版本号',
    name        VARCHAR(128) NULL COMMENT '快照名称',
    description VARCHAR(512) NULL COMMENT '快照描述',
    steps       LONGTEXT     NULL COMMENT '快照步骤JSON',
    params      TEXT         NULL COMMENT '快照入参声明JSON',
    outputs     TEXT         NULL COMMENT '快照出参映射JSON',
    created_by  BIGINT       NULL COMMENT '创建人用户ID',
    created_at  DATETIME     NULL COMMENT '创建时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_step_group_version (group_id, version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='步骤组资产版本快照';
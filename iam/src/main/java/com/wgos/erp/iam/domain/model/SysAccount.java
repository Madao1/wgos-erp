package com.wgos.erp.iam.domain.model;

import com.wgos.erp.common.model.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 系统账号 — IAM 核心聚合根
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class SysAccount extends BaseEntity {

    private String username;
    private String passwordHash;
    private String realName;
    private String mobile;
    private String email;
}

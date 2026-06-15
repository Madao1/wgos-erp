package com.wgos.erp.iam.domain.model;

import com.wgos.erp.common.model.BaseEntity;

/**
 * 权限点
 */
public class SysPermission extends BaseEntity {

    private String code;     // iam:user:create, project:budget:approve
    private String name;
    private String module;   // iam / project / supply_chain / finance
    private String description;
}

package com.wgos.erp.iam.domain.model;

import com.wgos.erp.common.model.BaseEntity;

/**
 * 系统角色聚合根
 */
public class SysRole extends BaseEntity {

    private String name;
    private String roleType; // system / business / project
    private String description;
}

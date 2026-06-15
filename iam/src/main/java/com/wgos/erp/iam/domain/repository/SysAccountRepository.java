package com.wgos.erp.iam.domain.repository;

import com.wgos.erp.iam.domain.model.SysAccount;
import java.util.Optional;

/**
 * 账号仓储接口 — DDD 仓储，实现类在 infrastructure 层
 */
public interface SysAccountRepository {

    Optional<SysAccount> findById(Long id);
    Optional<SysAccount> findByUsername(String username);
    SysAccount save(SysAccount account);
    void update(SysAccount account);
    void deleteById(Long id);
    boolean existsByUsername(String username);
}

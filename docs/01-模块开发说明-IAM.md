# WGOS ERP — 第一个模块开发说明

## 模块路径

```
wgos-erp/iam/ — 身份与权限管理模块
```

---

## 1. 项目总览

| 项目 | 值 |
|------|-----|
| 框架 | Spring Boot 3.4.4 + MyBatis Plus |
| 语言 | Java 21 |
| 数据库 | PostgreSQL 16 |
| 认证 | Sa-Token（JWT） |
| 架构 | DDD 模块化单体（Modular Monolith） |
| 构建 | Maven（10 个模块：common / iam / hr / party / bidding / project / supply-chain / finance / archive / workflow / report） |

### 模块间依赖规则

```
iam → common
party → common, iam
hr → common, iam
project → common, iam, party, hr
supply-chain → common, iam, party, project
finance → common, iam, party, project
...
```

- 下层模块不能依赖上层模块
- 跨模块调用通过 ApplicationService（非 DomainService）
- 跨模块数据修改通过领域事件（Event Bus），不允许直接操作其他模块的表

---

## 2. 每个模块的标准目录结构

以 `iam` 为例：

```
iam/
├── pom.xml
└── src/main/java/com/wgos/erp/iam/
    ├── interfaces/          # Controller + DTO + 路由
    │   └── AuthController.java
    ├── application/         # 应用服务（用例编排）
    │   └── UserApplicationService.java
    ├── domain/
    │   ├── model/           # 实体 + 值对象（聚合根）
    │   │   ├── SysAccount.java
    │   │   ├── SysRole.java
    │   │   └── SysPermission.java
    │   ├── repository/      # 仓储接口（MyBatis Plus 实现放在 infrastructure）
    │   │   └── SysAccountRepository.java
    │   └── event/           # 领域事件
    │       └── UserCreatedEvent.java
    └── infrastructure/      # MyBatis Plus Mapper + 事件发送实现
        └── SysAccountMapper.java
```

### DDD 分层职责

| 层 | 职责 | 禁止事项 |
|----|------|---------|
| **interfaces** | 参数校验、路由分发、DTO 转换 | 不能写业务逻辑、不能直接调用 Repository |
| **application** | 编排多个 DomainService/Repository、事务控制、事件发布 | 不能写 if/for 业务判断 |
| **domain** | 实体、值对象、聚合根、仓储接口、领域事件 | 不能依赖 Spring、不能依赖 infrastructure |
| **infrastructure** | MyBatis Plus Mapper 实现、HTTP 客户端、消息发送 | 不能反向依赖 domain 以外的层 |

---

## 3. IAM 模块表结构

```sql
-- 系统账号（聚合根）
sys_account
├── id            BIGSERIAL PK
├── username      VARCHAR(64) UNIQUE NOT NULL   -- 登录名
├── password_hash VARCHAR(256) NOT NULL          -- BCrypt 加密
├── real_name     VARCHAR(64)
├── mobile        VARCHAR(20)
├── email         VARCHAR(128)
├── is_active     BOOLEAN DEFAULT TRUE
├── created_at    TIMESTAMP
└── updated_at    TIMESTAMP

-- 系统角色（聚合根）
sys_role
├── id            BIGSERIAL PK
├── name          VARCHAR(64) UNIQUE NOT NULL
├── role_type     VARCHAR(32) DEFAULT 'system'   -- system / business / project
├── is_active     BOOLEAN DEFAULT TRUE
├── created_at    TIMESTAMP
└── updated_at    TIMESTAMP

-- 权限点
sys_permission
├── id            BIGSERIAL PK
├── code          VARCHAR(128) UNIQUE NOT NULL    -- iam:user:create
├── name          VARCHAR(128) NOT NULL
├── module        VARCHAR(64) NOT NULL             -- iam / project / finance
├── is_active     BOOLEAN DEFAULT TRUE
└── created_at    TIMESTAMP

-- 角色-权限关联
sys_role_permission
├── role_id       BIGINT FK → sys_role.id
└── permission_id BIGINT FK → sys_permission.id

-- 岗位
sys_position
├── id            BIGSERIAL PK
├── name          VARCHAR(128) NOT NULL
├── org_code      VARCHAR(64)
├── is_active     BOOLEAN DEFAULT TRUE
├── created_at    TIMESTAMP
└── updated_at    TIMESTAMP

-- 任岗关系（用户 ↔ 岗位）
sys_assignment
├── id            BIGSERIAL PK
├── account_id    BIGINT FK → sys_account.id
├── position_id   BIGINT FK → sys_position.id
├── is_primary    BOOLEAN DEFAULT FALSE
├── is_active     BOOLEAN DEFAULT TRUE
├── created_at    TIMESTAMP
├── updated_at    TIMESTAMP
└── UNIQUE (account_id, position_id)
```

---

## 4. 开发一个 API 的完整流程

### 4.1 定义实体（domain/model）

```java
// SysAccount.java
@Data
@EqualsAndHashCode(callSuper = true)
public class SysAccount extends BaseEntity {
    private String username;
    private String passwordHash;
    private String realName;
    private String mobile;
    private String email;
}
```

所有实体继承 `BaseEntity`，自带 `id / isActive / createdAt / updatedAt`。

### 4.2 定义仓储接口（domain/repository）

```java
// SysAccountRepository.java
public interface SysAccountRepository {
    Optional<SysAccount> findById(Long id);
    Optional<SysAccount> findByUsername(String username);
    SysAccount save(SysAccount account);
    void update(SysAccount account);
    boolean existsByUsername(String username);
}
```

### 4.3 实现 Mapper（infrastructure）

```java
// SysAccountMapper.java
@Mapper
public interface SysAccountMapper extends BaseMapper<SysAccount> {
    // MyBatis Plus 自动提供 CRUD
    // 自定义 SQL 写在 src/main/resources/mapper/SysAccountMapper.xml
}
```

### 4.4 实现仓储（infrastructure）

```java
// SysAccountRepositoryImpl.java
@Repository
@RequiredArgsConstructor
public class SysAccountRepositoryImpl implements SysAccountRepository {
    private final SysAccountMapper mapper;

    @Override
    public Optional<SysAccount> findById(Long id) {
        return Optional.ofNullable(mapper.selectById(id));
    }

    @Override
    public SysAccount save(SysAccount account) {
        mapper.insert(account);
        return account;
    }
    // ...
}
```

### 4.5 实现应用服务（application）

```java
// UserApplicationService.java
@Service
@RequiredArgsConstructor
@Transactional
public class UserApplicationService {
    private final SysAccountRepository accountRepository;
    private final ApplicationEventPublisher eventPublisher;

    public SysAccount createUser(CreateUserRequest request) {
        // 1. 校验用户名唯一
        if (accountRepository.existsByUsername(request.getUsername())) {
            throw new BusinessException("用户名已存在");
        }

        // 2. 创建账号
        SysAccount account = new SysAccount();
        account.setUsername(request.getUsername());
        account.setPasswordHash(BCrypt.hashpw(request.getPassword(), BCrypt.gensalt()));
        account.setRealName(request.getRealName());
        account.setMobile(request.getMobile());
        accountRepository.save(account);

        // 3. 发布领域事件
        eventPublisher.publishEvent(new UserCreatedEvent(
            account.getId(), account.getUsername(), account.getRealName()
        ));

        return account;
    }
}
```

### 4.6 定义 Controller（interfaces）

```java
// UserController.java
@RestController
@RequestMapping("/v1/users")
@RequiredArgsConstructor
public class UserController {
    private final UserApplicationService userService;

    @PostMapping
    public ApiResult<SysAccount> createUser(@Valid @RequestBody CreateUserRequest request) {
        SysAccount account = userService.createUser(request);
        return ApiResult.success(account);
    }

    @GetMapping("/{id}")
    public ApiResult<SysAccount> getUser(@PathVariable Long id) {
        return accountRepository.findById(id)
            .map(ApiResult::success)
            .orElseThrow(() -> new BusinessException(404, "用户不存在"));
    }
}
```

---

## 5. 第一个版本要完成的 API

| 方法 | 路径 | 说明 | 需要密码？ |
|------|------|------|-----------|
| POST | `/api/v1/users` | 创建用户 | ❌（注册可公开）|
| GET | `/api/v1/users/{id}` | 用户详情 | ✅ |
| PUT | `/api/v1/users/{id}` | 更新用户 | ✅ |
| GET | `/api/v1/users` | 用户列表（分页） | ✅ |
| POST | `/api/v1/roles` | 创建角色 | ✅ |
| PUT | `/api/v1/roles/{id}/permissions` | 分配权限 | ✅ |
| POST | `/api/v1/assignments` | 任岗 | ✅ |
| POST | `/api/v1/auth/login` | 登录 → JWT | ❌ |
| GET | `/api/v1/auth/me` | 当前用户信息 | ✅ |
| GET | `/api/v1/auth/me/permissions` | 当前用户权限列表 | ✅ |

---

## 6. 开发规范要求

### Java 代码规范
- 类名：大驼峰（SysAccountController）
- 方法名：小驼峰（createUser / findById）
- 常量：全大写（MAX_LOGIN_ATTEMPTS）
- 包名：全小写（com.wgos.erp.iam.interfaces）

### API 规范
- 路径：`/api/v1/{module}/{resource}/{id}/{action}`
- 返回：统一 `ApiResult<T>` 包装
- 分页请求参数：`page` / `size`
- 分页返回：`{items, total, page, size}`
- 错误码：400 业务错误 / 401 未登录 / 403 无权限 / 404 不存在 / 500 系统错误

### 数据库规范
- 所有表必须 `is_active`（软删不用 DELETE）
- 必须 `created_at` / `updated_at`
- 索引命名：`idx_{表名}_{字段}`
- 唯一约束命名：`uq_{表名}_{字段}`
- 全部参数化查询，禁止 SQL 拼接

### 事务规范
- ApplicationService 方法上加 `@Transactional`
- 一个事务只修改一个聚合
- 跨聚合数据变更通过领域事件最终一致

### 安全规范
- 密码 BCrypt 加密存储
- JWT Token 存 Sa-Token Redis
- 敏感接口权限校验 `@SaCheckPermission("iam:user:create")`

---

## 7. 启动方式

```bash
# 1. 启动数据库
cd deploy
docker compose up -d db

# 2. 编译运行
cd ..
mvn clean install -DskipTests
mvn spring-boot:run -pl iam

# 或者本地开发直接运行 WgosErpApplication.java
```

## 8. 现有文件清单

```
D:\wgos\wgos-erp\iam\src\main\java\com\wgos\erp\iam\
├── domain/
│   ├── model/
│   │   ├── SysAccount.java       ✅
│   │   ├── SysRole.java          ✅
│   │   └── SysPermission.java    ✅
│   ├── repository/
│   │   └── SysAccountRepository.java  ✅
│   └── event/
│       └── UserCreatedEvent.java ✅
│
├── application/       ← 待开发
├── infrastructure/    ← 待开发
└── interfaces/         ← 待开发
```

Domain 层已就绪，Application / Infrastructure / Interfaces 层需要技术人员补全。

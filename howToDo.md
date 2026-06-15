# IAM Module — Phase 1 开发指引 (How To Do)

## 一、现状分析

| 层 | 现有文件 | 状态 |
|----|---------|------|
| domain/model | SysAccount, SysRole, SysPermission | ✅ 已有（SysRole/SysPermission 缺 @Data） |
| domain/repository | SysAccountRepository | ✅ 已有（需补充分页方法） |
| domain/event | UserCreatedEvent | ✅ 已有 |
| application | — | ❌ 待建 |
| infrastructure | — | ❌ 待建 |
| interfaces | — | ❌ 待建 |

**关键缺口：** 数据库缺少 `sys_account_role` 表（账号↔角色关联），现有 schema 无法将用户与角色绑定，必须新增。

---

## 二、需要实现的 10 个 API

| 方法 | 路径 | 是否需要登录 |
|------|------|------------|
| POST | `/api/v1/auth/login` | ❌ 公开 |
| GET | `/api/v1/auth/me` | ✅ |
| GET | `/api/v1/auth/me/permissions` | ✅ |
| POST | `/api/v1/users` | ❌ 公开 |
| GET | `/api/v1/users/{id}` | ✅ |
| PUT | `/api/v1/users/{id}` | ✅ |
| GET | `/api/v1/users` | ✅ 分页 |
| POST | `/api/v1/roles` | ✅ |
| PUT | `/api/v1/roles/{id}/permissions` | ✅ 全量替换 |
| POST | `/api/v1/assignments` | ✅ 任岗 |

---

## 三、实现步骤（按顺序执行）

### 步骤 1 — 依赖 & 配置

**修改 `iam/pom.xml`，新增两个依赖：**
```xml
<!-- BCrypt 密码加密，Apache 2.0，Spring Boot BOM 管理版本 -->
<dependency>
    <groupId>org.springframework.security</groupId>
    <artifactId>spring-security-crypto</artifactId>
</dependency>

<!-- Sa-Token JWT 无状态模式（无需 Redis） -->
<dependency>
    <groupId>cn.dev33</groupId>
    <artifactId>sa-token-jwt</artifactId>
    <version>1.40.0</version>
</dependency>
```

**修改 `src/main/resources/application.yml`，在 `sa-token:` 块补充：**
```yaml
sa-token:
  jwt-secret-key: ${SA_TOKEN_JWT_SECRET:wgos-erp-jwt-secret-2026-change-in-prod}
```

---

### 步骤 2 — 数据库迁移

**新建 `db/init/02-iam-account-role.sql`：**
```sql
CREATE TABLE IF NOT EXISTS sys_account_role (
    account_id  BIGINT NOT NULL REFERENCES sys_account(id),
    role_id     BIGINT NOT NULL REFERENCES sys_role(id),
    PRIMARY KEY (account_id, role_id)
);
CREATE INDEX IF NOT EXISTS idx_sys_account_role_account ON sys_account_role(account_id);
CREATE INDEX IF NOT EXISTS idx_sys_account_role_role    ON sys_account_role(role_id);
```
> 沿用 `sys_role_permission` 的模式：联结表不加 id / is_active / 时间戳。

---

### 步骤 3 — Domain 层补全

#### 3.1 修复已有模型（加 @Data）

`SysRole.java` 和 `SysPermission.java` 缺少 Lombok 注解，MyBatis Plus 绑定会失败，需加：
```java
@Data
@EqualsAndHashCode(callSuper = true)
```

#### 3.2 新增三个 Domain Model

| 文件 | 继承 | 字段 |
|------|------|------|
| `SysPosition.java` | BaseEntity | `name`, `orgCode` |
| `SysAssignment.java` | BaseEntity | `accountId`(Long), `positionId`(Long), `isPrimary`(Boolean) |
| `SysAccountRole.java` | **不继承 BaseEntity** | `accountId`, `roleId`（联结表值对象） |

> `SysAssignment` 和 `SysAccountRole` 用 Long ID 引用其他聚合，不直接持有对象（DDD 边界规则）。

#### 3.3 新增 Repository 接口

| 接口 | 关键方法 |
|------|---------|
| `SysRoleRepository` | `findById`, `save`, `existsByName` |
| `SysPermissionRepository` | `findAllById(List<Long>)`, `findByAccountId(Long)` |
| `SysPositionRepository` | `findById` |
| `SysAssignmentRepository` | `save`, `existsByAccountIdAndPositionId` |
| `SysAccountRoleRepository` | `findRoleIdsByAccountId`, `findRoleCodesByAccountId`, `deleteByRoleId`, `saveAll` |
| `SysRolePermissionRepository` | `findPermissionIdsByRoleId`, `deleteByRoleId`, `saveRolePermissions` |

**修改已有接口 `SysAccountRepository`，补充两个方法：**
```java
List<SysAccount> findPage(int offset, int size);
long countActive();
```

---

### 步骤 4 — Infrastructure 层

#### 4.1 Mapper 接口

| Mapper | 方式 |
|--------|------|
| SysAccountMapper | `extends BaseMapper<SysAccount>` |
| SysRoleMapper | `extends BaseMapper<SysRole>` |
| SysPermissionMapper | `extends BaseMapper<SysPermission>`，自定义 `findByAccountId` |
| SysPositionMapper | `extends BaseMapper<SysPosition>` |
| SysAssignmentMapper | `extends BaseMapper<SysAssignment>` |
| SysAccountRoleMapper | **不继承 BaseMapper**（复合主键），用 `@Insert` / `@Delete` / `@Select` |
| SysRolePermissionMapper | **不继承 BaseMapper**，注解式 SQL |

#### 4.2 Mapper XML（放在 `iam/src/main/resources/mapper/`）

**SysAccountMapper.xml** — findPage (LIMIT/OFFSET) + countActive

**SysPermissionMapper.xml** — findByAccountId 四表联查：
```sql
SELECT DISTINCT p.*
FROM sys_permission p
JOIN sys_role_permission rp ON rp.permission_id = p.id
JOIN sys_account_role    ar ON ar.role_id = rp.role_id
WHERE ar.account_id = #{accountId}
  AND p.is_active = TRUE
ORDER BY p.module, p.code
```

#### 4.3 Repository 实现类

每个接口对应一个 `@Repository` 实现，注入对应 Mapper：
- 用 `LambdaQueryWrapper` 实现类型安全查询
- 软删除 = 将 `isActive` 设为 false，调用 `updateById()`，**不执行 DELETE**

#### 4.4 StpInterfaceImpl（Sa-Token 权限集成）

```java
// iam/.../infrastructure/security/StpInterfaceImpl.java
@Component
public class StpInterfaceImpl implements StpInterface {

    @Override
    public List<String> getPermissionList(Object loginId, String loginType) {
        // 查询 permissionRepository.findByAccountId → 返回 permission code 列表
        Long accountId = Long.valueOf(loginId.toString());
        return permissionRepository.findByAccountId(accountId)
            .stream()
            .map(SysPermission::getCode)
            .toList();
    }

    @Override
    public List<String> getRoleList(Object loginId, String loginType) {
        // 查询 sysAccountRoleRepository.findRoleCodesByAccountId → 返回 role code 列表
        Long accountId = Long.valueOf(loginId.toString());
        return sysAccountRoleRepository.findRoleCodesByAccountId(accountId);
    }
}
```

> 使用 **Sa-Token 原生 RBAC**，无需引入 Casbin。权限和角色列表由 Sa-Token 自动缓存。

#### 4.5 使用 Sa-Token 原生注解鉴权

```java
// Controller 层注解示例：
@SaCheckLogin                    // 检查登录
@SaCheckRole("admin")            // 检查角色
@SaCheckPermission("user:create") // 检查权限
```

#### 4.6 SecurityConfig（BCrypt Bean）

```java
@Configuration
public class SecurityConfig {
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
```

---

### 步骤 5 — Application 层

#### 5.1 Command / Result 对象（Java Record）

**Commands（`application/command/`）：**
- `CreateUserCommand(username, password, realName, mobile, email)`
- `UpdateUserCommand(id, realName, mobile, email)`
- `CreateRoleCommand(name, roleType, description)`
- `AssignPermissionsCommand(roleId, List<Long> permissionIds)`
- `CreateAssignmentCommand(accountId, positionId, isPrimary)`
- `LoginCommand(username, password)`

**Results（`application/result/`）：**
- `LoginResult(token, accountId, username, realName)`
- `PageResult<T>(items, total, page, size)`

#### 5.2 Application Service

| 类 | 负责的 API |
|----|-----------|
| `UserApplicationService` | POST/GET/PUT /users, GET /users（分页） |
| `AuthApplicationService` | POST /auth/login, GET /auth/me, GET /auth/me/permissions |
| `RoleApplicationService` | POST /roles, PUT /roles/{id}/permissions |
| `AssignmentApplicationService` | POST /assignments |

**关键业务逻辑：**
- `createUser` → 校验用户名唯一 → BCrypt 加密密码 → 保存 → 发布 `UserCreatedEvent`
- `login` → 查用户 → `passwordEncoder.matches()` → 检查 isActive → `StpUtil.login(id)` → 返回 token
- `assignPermissions` → 全量替换（先 deleteByRoleId，再 saveRolePermissions）

---

### 步骤 6 — Interfaces 层

#### 6.1 Request DTO（带校验注解）

| DTO | 关键校验 |
|-----|---------|
| `CreateUserRequest` | `@NotBlank username`, `@NotBlank @Size(min=6) password` |
| `UpdateUserRequest` | 字段全部可选 |
| `CreateRoleRequest` | `@NotBlank name`, `@NotBlank roleType` |
| `AssignPermissionsRequest` | `@NotEmpty List<Long> permissionIds` |
| `CreateAssignmentRequest` | `@NotNull accountId`, `@NotNull positionId` |
| `LoginRequest` | `@NotBlank username`, `@NotBlank password` |

#### 6.2 Response DTO

- `UserResponse` — 剥除 `passwordHash`，提供静态工厂 `from(SysAccount)`
- `RoleResponse` — `from(SysRole)`
- `PermissionResponse` — `from(SysPermission)`
- `LoginResponse` — 包装 `LoginResult`

#### 6.3 Controller（路径相对于 context-path `/api/v1`）

| Controller | @RequestMapping | 公开接口 |
|-----------|----------------|---------|
| `AuthController` | `/auth` | POST /login |
| `UserController` | `/users` | POST /（注册） |
| `RoleController` | `/roles` | — |
| `AssignmentController` | `/assignments` | — |

受保护接口加 `@SaCheckLogin`。

---

### 步骤 7 — 配置类

**`GlobalExceptionHandler`（`@RestControllerAdvice`）：**
| 异常 | 响应 |
|------|------|
| `BusinessException` | `ApiResult.error(ex.getCode(), ex.getMessage())` |
| `NotLoginException`（Sa-Token） | `ApiResult.error(401, "请先登录")` |
| `MethodArgumentNotValidException` | `ApiResult.error(400, 第一个字段错误信息)` |
| `Exception` | `ApiResult.error(500, "系统错误")` |

**`SaTokenConfig`（`implements WebMvcConfigurer`）：**
- 注册 `SaInterceptor` 拦截 `/**`
- 排除 `POST /auth/login` 和 `POST /users`（公开接口）

---

## 四、完整文件清单（按创建顺序）

```
# 配置
iam/pom.xml                                              修改
src/main/resources/application.yml                       修改

# DB
db/init/02-iam-account-role.sql                          新建

# Domain — 修复
iam/.../domain/model/SysRole.java                        修改（加 @Data）
iam/.../domain/model/SysPermission.java                  修改（加 @Data）

# Domain — 新增模型
iam/.../domain/model/SysPosition.java                    新建
iam/.../domain/model/SysAssignment.java                  新建
iam/.../domain/model/SysAccountRole.java                 新建

# Domain — 仓储接口
iam/.../domain/repository/SysAccountRepository.java      修改（补充2方法）
iam/.../domain/repository/SysRoleRepository.java         新建
iam/.../domain/repository/SysPermissionRepository.java   新建
iam/.../domain/repository/SysPositionRepository.java     新建
iam/.../domain/repository/SysAssignmentRepository.java   新建
iam/.../domain/repository/SysAccountRoleRepository.java  新建
iam/.../domain/repository/SysRolePermissionRepository.java 新建

# Infrastructure — Mapper 接口
iam/.../infrastructure/mapper/SysAccountMapper.java      新建
iam/.../infrastructure/mapper/SysRoleMapper.java         新建
iam/.../infrastructure/mapper/SysPermissionMapper.java   新建
iam/.../infrastructure/mapper/SysPositionMapper.java     新建
iam/.../infrastructure/mapper/SysAssignmentMapper.java   新建
iam/.../infrastructure/mapper/SysAccountRoleMapper.java  新建
iam/.../infrastructure/mapper/SysRolePermissionMapper.java 新建

# Infrastructure — Mapper XML
iam/src/main/resources/mapper/SysAccountMapper.xml       新建
iam/src/main/resources/mapper/SysPermissionMapper.xml    新建

# Infrastructure — Repository 实现
iam/.../infrastructure/repository/SysAccountRepositoryImpl.java    新建
iam/.../infrastructure/repository/SysRoleRepositoryImpl.java       新建
iam/.../infrastructure/repository/SysPermissionRepositoryImpl.java 新建
iam/.../infrastructure/repository/SysPositionRepositoryImpl.java   新建
iam/.../infrastructure/repository/SysAssignmentRepositoryImpl.java 新建
iam/.../infrastructure/repository/SysAccountRoleRepositoryImpl.java 新建
iam/.../infrastructure/repository/SysRolePermissionRepositoryImpl.java 新建

# Infrastructure — 安全集成
iam/.../infrastructure/security/StpInterfaceImpl.java    新建
iam/.../config/SecurityConfig.java                       新建

# Application — Command / Result
iam/.../application/command/CreateUserCommand.java       新建
iam/.../application/command/UpdateUserCommand.java       新建
iam/.../application/command/CreateRoleCommand.java       新建
iam/.../application/command/AssignPermissionsCommand.java 新建
iam/.../application/command/CreateAssignmentCommand.java 新建
iam/.../application/command/LoginCommand.java            新建
iam/.../application/result/LoginResult.java              新建
iam/.../application/result/PageResult.java               新建

# Application — Service
iam/.../application/UserApplicationService.java          新建
iam/.../application/AuthApplicationService.java          新建
iam/.../application/RoleApplicationService.java          新建
iam/.../application/AssignmentApplicationService.java    新建

# Interfaces — DTO
iam/.../interfaces/dto/request/CreateUserRequest.java    新建
iam/.../interfaces/dto/request/UpdateUserRequest.java    新建
iam/.../interfaces/dto/request/CreateRoleRequest.java    新建
iam/.../interfaces/dto/request/AssignPermissionsRequest.java 新建
iam/.../interfaces/dto/request/CreateAssignmentRequest.java  新建
iam/.../interfaces/dto/request/LoginRequest.java         新建
iam/.../interfaces/dto/response/UserResponse.java        新建
iam/.../interfaces/dto/response/RoleResponse.java        新建
iam/.../interfaces/dto/response/PermissionResponse.java  新建
iam/.../interfaces/dto/response/LoginResponse.java       新建

# Interfaces — Controller
iam/.../interfaces/AuthController.java                   新建
iam/.../interfaces/UserController.java                   新建
iam/.../interfaces/RoleController.java                   新建
iam/.../interfaces/AssignmentController.java             新建

# Config
iam/.../config/GlobalExceptionHandler.java               新建
iam/.../config/SaTokenConfig.java                        新建
```

**合计：约 55 个文件（新建 ~52，修改 ~4）**

---

## 五、验证方式

```bash
# 1. 启动数据库（首次需重建以应用新迁移脚本）
cd deploy && docker compose down -v && docker compose up -d db

# 2. 编译
cd .. && mvn clean install -DskipTests

# 3. 运行
mvn spring-boot:run

# 4. 注册用户（公开接口）
curl -X POST http://localhost:8080/api/v1/users \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"admin123","realName":"管理员"}'

# 5. 登录
curl -X POST http://localhost:8080/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"admin123"}'
# → 获得 token

# 6. 验证受保护接口
TOKEN="从上面响应取得"
curl http://localhost:8080/api/v1/auth/me -H "Authorization: $TOKEN"
curl "http://localhost:8080/api/v1/users?page=1&size=10" -H "Authorization: $TOKEN"
curl http://localhost:8080/api/v1/auth/me/permissions -H "Authorization: $TOKEN"
```

所有响应格式：`{"ok":true,"data":{...},"message":"..."}`

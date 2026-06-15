# WGOS ERP — 工程技术规范

---

## 第一章 总体原则

1. **主链路驱动** — 所有开发围绕「经营获取 → 项目主档 → 需求 → 采购 → 成本 → 指标」主链路
2. **指标可追溯** — 每个经营指标都必须能追溯到七份基础数据表中的权威来源
3. **底账唯一** — 每个正式底账只有一个写入口，其他模块只能读

## 第二章 后端规范（Java / Spring Boot）

### 项目结构（DDD 模块）
```
com.wgos.erp/{module}/
├── interfaces/      # Controller + DTO
├── application/     # ApplicationService
├── domain/          # Entity + ValueObject + Repository 接口 + DomainEvent
├── infrastructure/  # MyBatis Plus 实现 + 消息发送
└── config/          # 模块配置
```

### API 规范
- RESTful 命名：`/api/v1/{module}/{resource}/{id}/{action}`
- OpenAPI 3.0 注解，所有接口自动生成文档
- 分页统一：`{items, total, page, size}`
- 返回统一包装：`{ok, data, message}`

### 错误处理
- 业务异常继承 `BusinessException(message, code)`
- 全局 `@RestControllerAdvice` 统一拦截
- 不 print(e)、不 e.printStackTrace()

## 第三章 数据库规范

### 建表
- 所有表必须 `created_at` / `updated_at`
- 软删除用 `is_active BOOLEAN DEFAULT TRUE`，不用 DELETE
- 索引命名：`idx_{表名}_{字段}`
- 唯一约束命名：`uq_{表名}_{字段}`

### 查询
- 全部参数化查询（MyBatis Plus `#{}`），不拼接 SQL
- 分页必须带 ORDER BY，不依赖默认排序
- 百万级以上加 explain 确认走索引

### 七份基础数据表（只读约束）
- 公共底座、组织任岗、招投标、项目管理、物资供应链、服务供应链、经营财务
- AI 不得修改这些表的字段定义，只能扩展索引

## 第四章 前端规范

- Ant Design + TypeScript，不混搭其他 UI 库
- 图表统一用 recharts
- 字体：标题 24px/700，正文 16px，辅助 14px
- 页面加载必须有 Loading 状态，异常有 Error 提示
- API 调用统一拦截器处理 401 → 跳转登录

## 第五章 安全规范

- 密码 BCrypt 加密
- 不走明文 Token，用 JWT + Redis 黑名单
- API Key 走 Header `X-API-Key`
- 所有输入做参数校验，不做 SQL 拼接

## 第六章 Git 规范

- commit message：`{type}({scope}): {描述}`
- type: feat / fix / refactor / docs / test / chore
- 不 commit 编译失败的代码
- 不 commit 敏感信息（.env、密码、Key）

# 历史剪切板项目全面优化计划

## 概览
- 修复 18 处缺失 try-catch
- 提取 3 个公共模块（copyItem、editMode、confirmAsync）
- 增加 5 个功能（批量复制、排序、清空回收站、搜索长按、回收站长按）
- 性能优化（导入 N+1→批量、enforceLimit SQL优化）
- 清理死代码（truncate、showExpandBtn、未使用CSS、空handler）

## 文件变更清单

### 阶段 0：新建工具文件
| 文件 | 操作 |
|------|------|
| utils/clipboard-utils.js | 新建 - copyToClipboard(content) |
| mixins/editMode.js | 新建 - 批量编辑模式 mixin |
| utils/utils.js | +confirmAsync() / -truncate() |

### 阶段 1：DB 层
| utils/db.js | +findByContents() / 优化enforceLimit / deleteCategory加事务 |

### 阶段 2：组件
| components/ClipItem.vue | 移除 showExpandBtn |
| components/BatchToolbar.vue | +showCopy prop、+复制按钮 |

### 阶段 3：页面（4个并行）
| pages/index/index.vue | mixin + 10处try-catch + 排序 + batchCopy |
| pages/favorites/favorites.vue | mixin + 3处try-catch + batchCopy |
| pages/recycle/recycle.vue | mixin + 3处try-catch + 清空回收站 + 长按 |
| pages/search/search.vue | +长按菜单 |

### 阶段 4：CSS清理
| App.vue | 删除5个未使用工具类 |
| settings.vue | 删除.setting-value.danger |

### 阶段 5：导入性能
| utils/export.js | importRecords批量查重 |

## 验证
- 编译通过，首页/收藏/回收站/搜索功能正常
- 导入大文件无N+1查询

# 一条弹幕怎样出现在屏幕上

[← Danmaku](README.md)　/　[测试记录](TESTING.md)　/　[渲染参数](src/main/resources/config.yml)

两个人站在同一个位置，一个人开全屏，另一个人只看上方。能分开设置，靠的是**每个观看者各自排队、各自生成实体**。

## 从输入到显示

| 阶段 | 发生了什么 | 代码 |
| --- | --- | --- |
| 收到消息 | 指令和聊天共用校验。检查权限、长度、个人冷却和每秒接收量 | [Danmaku](src/main/java/cn/danmaku/Danmaku.java) · [Gate](src/main/java/cn/danmaku/Gate.java) |
| 确定样式 | 记下作者名、字号和着色后的 Adventure 文本，不持有 `Player` 引用。作者下线，消息也能继续走完 | [Barrage](src/main/java/cn/danmaku/Barrage.java) |
| 分配轨道 | 在摄像机平面上估算字宽，为曲线留出最大活动范围。每位观看者的在途消息共用一个线速度，变速时保留已走距离 | [Tracks](src/main/java/cn/danmaku/Tracks.java) |
| 显示与回收 | 一个同步循环更新画面。生成时先隐藏 `TextDisplay`，再对指定玩家调用 `showEntity`。不写入世界存档 | [Renderer](src/main/java/cn/danmaku/Renderer.java) |

关掉观看会清空个人队列和在途实体。重新打开只收新消息。切换世界、会话结束或插件停用时也会清理。每帧生成量和全服实体数都有上限，避免积压的消息在同一刻全部出现。

## 设置如何保存

- **菜单**用自定义 `InventoryHolder` 识别。操作延迟到下一 tick，再检查玩家是否还在原菜单。
- **聊天输入**只在异步事件中读取并发路由状态，实际处理交回主线程。`BasicCommand` 负责命令补全和权限。
- **个人档案**按 UUID 索引，每次修改都生成快照，退出和停服时收尾。见 [Profiles](src/main/java/cn/danmaku/Profiles.java)。
- **全服规则**先解析和校验。管理指令写盘成功后才切换规则，见 [Rules](src/main/java/cn/danmaku/Rules.java)。

## 怎样验证

协议客户端能核对实体编号、位移和缩放。最终画面还取决于窗口、视野和字体，服务端只能近似计算投影。测试时把 [协议结果](TESTING.md) 和 [原版客户端目视检查](TESTING.md#原版客户端目视复核建议) 分开记录。

# WordFlow · Web 重设计与 P10 配图整合
基线：`feat/web-ui-redesign-p1` / bfb52e3979cc47f119f070172329c41c58e92c08。
素材来源：`wordflow-p10-scene-photos` / af35b45a406fa7a6529a6223da5e386119ae3285。
保留重设计及新业务页面，补回遗漏的 35 张授权素材；Web/Android 均有 93 张图、80 个词头。补图不改变词库、用户数据、学习记录、API 或线上部署。
重设计的场景练习在完成两轮后显示图片；结果页按两轮分别显示准确对应的图，无授权匹配则显示占位。浏览卡片仅匹配实际例句，不按唯一搭配猜图。旧 P10 文档所述的构建导出方式和揭晓时序是当时实现；此分支以新版 public 素材和完成后揭晓为准。
验收：Web npm test 7/7，含清单/图片字节一致、署名、80 词头、全部轮次匹配、depart from 不同图、purchase a ticket 仅第一轮有图及例句变更不继承图；npm run build 通过，dist 含 93 JPG。未运行 Android 构建、实体设备、浏览器交互或正式服务测试。没有部署。

# LotFlow Web

LotFlow 的桌面端前端，覆盖公开拍场、用户工作台和运营后台。当前只提供桌面布局，不包含手机页面或移动端导航。

## 技术栈

- Vue 3 + TypeScript + Vite
- Vue Router + Pinia
- Element Plus
- Lucide Vue

## 本地运行

先启动 LotFlow 后端（默认 `http://localhost:8080`），然后执行：

```powershell
cd E:\Study\A\LotFlow\web
npm install
npm run dev
```

开发地址为 `http://127.0.0.1:5173`。Vite 会把 `/api` 请求代理到后端 `http://localhost:8080`。

生产构建与代码检查：

```powershell
npm run build
npm run lint
```

## 数据来源

所有页面只读取真实业务数据。尚未完成的能力会显示“正在完善”或“暂不可用”，不会用本地数据伪造余额、订单、审核证据或资金状态。

登录、出价、下单、付款、消息和管理员处置均需要真实 JWT 鉴权。AI 只提供建议、检索、摘要和解释，不执行资金、成交或最终审核动作。

## 目录

```text
src/
├── api/          # REST 调用与会话存储
├── components/   # 通用布局和业务展示组件
├── layouts/      # 公开端、用户端、管理端布局
├── router/       # 路由与鉴权入口
├── stores/       # Pinia 状态
├── styles/       # 桌面端设计系统与页面样式
├── types/        # API 类型
├── utils/        # 金额、日期和状态格式化
└── views/        # 页面
```

前端不保存模型 API Key。模型调用、资金、成交和最终审核均由后端负责。

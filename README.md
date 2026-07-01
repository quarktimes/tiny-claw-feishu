# tiny-claw-feishu

极简 AI Agent "操作系统"的 Java 实现，集成飞书（Lark）机器人。

基于 **辛架工程（Harness Engineering）** 理念，只暴露四个图灵完备的原子工具给 LLM：
**Read**、**Write**、**Edit**、**Bash**。

## 构建

```bash
mvn clean package
```

## 运行

### CLI 模式
```bash
java -jar target/tiny-claw-feishu-1.0.0.jar -prompt "你的任务" -dir ./workspace
```

### 飞书机器人模式
```bash
export ZHIPU_API_KEY=your_key
export FEISHU_APP_ID=your_id
export FEISHU_APP_SECRET=your_secret
java -cp target/tiny-claw-feishu-1.0.0.jar com.tinyclaw.BotServer
```

### 基准测试模式
```bash
export ZHIPU_API_KEY=your_key
java -cp target/tiny-claw-feishu-1.0.0.jar com.tinyclaw.BenchmarkRunner
```

## 环境变量

| 变量 | 必需 | 说明 |
|------|------|------|
| `ZHIPU_API_KEY` | ✅ | 智谱 AI API Key |
| `FEISHU_APP_ID` | 服务模式 | 飞书应用 App ID |
| `FEISHU_APP_SECRET` | 服务模式 | 飞书应用 App Secret |

## 项目结构

参见 [CLAUDE.md](./CLAUDE.md)。

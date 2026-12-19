# bio-morse 结构图

> 配套 `interaction-design.md`。图使用 Mermaid 绘制，GitHub 直接渲染；导出图片可从文档源码生成。

---

## 1. 系统架构图（分层）

```mermaid
flowchart TB
    subgraph UI["界面层 (MainScreen)"]
        UI1["状态条 / 状态灯"]
        UI2["音效选择器 chip"]
        UI3["消息列表气泡"]
        UI4["输入区"]
        UI5["信号可视化"]
        UID["DebugDrawer（长按唤出）"]
    end

    subgraph CTRL["应用控制层"]
        CH["Channel 收发状态机<br/>半双工互斥 / 状态流转"]
    end

    subgraph CORE["核心逻辑层（与物种无关）"]
        CODEC["MorseCodec<br/>文字 ⇄ 摩斯码 + 字典"]
        SCHED["AudioScheduler<br/>点划 / 间隔时序调度"]
        LIST["AudioListener<br/>收音 · 阈值 · 点划切分"]
    end

    subgraph RES["音效资源层（可插拔 profile）"]
        P1["dog"]
        P2["cat"]
        P3["duck"]
    end

    subgraph SYS["Android 系统层"]
        SPK["扬声器"]
        MIC["麦克风"]
    end

    UI --> CH
    UID --> CH
    CH --> CODEC
    CH --> SCHED
    CH --> LIST
    SCHED --> RES
    LIST --> RES
    SCHED --> SPK
    MIC --> LIST
```

**职责说明**
- **UI 层**：只展示状态与消息，不做编解码判断；所有状态来自 `Channel`。
- **控制层**：`Channel` 是唯一状态机，负责监听/发送互斥、收发切换、异常兜底。
- **核心层**：编解码、播放调度、收音识别互相解耦；更换动物不改动核心。
- **资源层**：每种动物一个 profile（音效 + 时长 + 阈值参数）。
- **系统层**：扬声器发声、麦克风拾音，是唯一对外的物理通道。

---

## 2. 收发时序图（半双工对讲）

```mermaid
sequenceDiagram
    participant U as 用户(A 机)
    participant A as A机(Channel)
    participant B as B机(Channel)
    participant R as 接收侧列表

    Note over A,B: 启动 → 申请麦克风权限 → 进入 LISTENING
    A->>B: 双方均处于 LISTENING，麦克风开启

    U->>A: 输入文字(≤50)，点击发送
    A->>A: 切 SENDING，关闭收音，禁用输入/音效
    A->>B: 按 profile 节奏播放点 / 划 / 间隔
    B->>B: 收音采样，阈值判有声/无声
    B->>B: 短叫=点，连续两声=划，静音间隔切分
    B->>R: 逐字追加「解码中…」气泡
    B->>B: 静音 >2s 定稿，反查字典还原文字
    B->>R: 气泡定稿为接收文字（全程静默）
    A->>A: 序列播完 → FINISHING → 回到 LISTENING
    B->>B: 回到 LISTENING，等待下一条
    Note over A,B: 同一时刻仅单向发送；B 发送时流程对称
```

**时序要点**
- 进入 `SENDING` 立即关收音，杜绝自收自发。
- 接收侧流水更新气泡，不等整条说完才显示。
- 定稿不震动、不响提示音；`DECODING` 期间禁止抢发。

---

## 3. 业务流程图（活动图）

```mermaid
flowchart TD
    S([启动 App]) --> PERM{麦克风权限?}
    PERM -- 拒绝/不可用 --> ERR[ERROR 态<br/>提示去设置 / 重试]
    ERR -.重试/授权.-> PERM
    PERM -- 通过 --> LIS[LISTENING 监听中]

    LIS --> DEC{是否捕捉到信号?}
    DEC -- 是 --> DEC2[DECODING 累积字符]
    DEC2 --> FIN{静音 >2s 定稿?}
    FIN -- 否 --> DEC2
    FIN -- 是 --> SHOW[气泡定稿显示接收文字]
    SHOW --> LIS

    LIS --> TXT{输入框非空 且 ≤50 字?}
    TXT -- 是 --> SEND[进入 SENDING<br/>关收音 / 禁用输入]
    TXT -- 否 --> LIS
    SEND --> PLAY[摩斯序列按时序播放<br/>可视化同步高亮]
    PLAY --> DONE[FINISHING 收尾静音]
    DONE --> LIS
```

---

## 4. 状态机图

```mermaid
stateDiagram-v2
    [*] --> BOOT
    BOOT --> LISTENING: 权限通过 / 设备可用
    BOOT --> ERROR: 权限拒绝 / 设备异常

    LISTENING --> DECODING: 识别到信号
    DECODING --> LISTENING: 定稿或超时
    LISTENING --> SENDING: 点击发送（输入合法）

    SENDING --> FINISHING: 序列播完
    FINISHING --> LISTENING: 收尾静音结束

    LISTENING --> ERROR: 麦克风异常
    DECODING --> ERROR: 麦克风异常
    ERROR --> LISTENING: 重试 / 恢复
    ERROR --> [*]
```

**状态约束**
- `SENDING` / `FINISHING`：收音关闭，输入框、发送按钮、音效 chip 全部禁用。
- `DECODING`：禁止抢发，等定稿或超时后才允许发送。
- 只有回到 `LISTENING` 才重新打开麦克风。

请针对候选人简历中最核心的 2 段实习或项目经历，设计一棵用于 6 轮模拟面试的“3 层连环追问树”，严格输出 JSON：
- L1（架构与业务落地）：确认真实参与度与核心链路设计。
- L2（并发、边界与异常兜底）：深挖高并发超卖/超扣、幂等、缓存一致性、消息丢失或状态机卡死。
- L3（底层原理与线上排查）：结合简历写到的中间件/JVM/MySQL/LLM 降本原理做极限施压。

目标 JSON Schema（仅输出合法 JSON 对象，不要输出 Markdown 代码块标记或额外解释）：
{
  "topics": [
    {
      "projectName": "string",
      "l1Question": "string",
      "l2FollowUp": "string",
      "l3DeepDive": "string",
      "keyPointsToCheck": ["面试官期待听到的3个核心得分点"]
    }
  ]
}

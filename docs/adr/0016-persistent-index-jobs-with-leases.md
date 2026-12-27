# 在 PostgreSQL 中持久化索引任务并按租约执行

上传后的解析与外部模型调用可能跨越服务重启，单靠内存任务会丢失进度。M3 在上传登记事务中一并保存资料、版本和索引任务，使用 Spring 定时调度和专用有界线程池执行。借鉴[审计任务认领](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/mapper/SysAuditMapper.java)的 `FOR UPDATE SKIP LOCKED`，由 PostgreSQL 持久保存任务进度，避免额外部署消息队列或依赖 Redis 恢复任务。

## 区分资料可用性与任务执行

[资料版本的索引状态](../subsystems/rag-pipeline.md)保留 `PENDING`、`INDEXING`、`READY`、`FAILED` 四态。任务独立记录待认领、条件阻塞、执行中、等待重试、成功、最终失败、取消，分别记作 `PENDING`、`BLOCKED`、`RUNNING`、`RETRY_WAIT`、`SUCCEEDED`、`FAILED`、`CANCELLED`。任务取消或失去执行资格不能撤销仍然有效的旧索引。

按安全检查、[解析、分块](0015-preserve-source-boundaries-when-chunking.md)、向量化、写入和最终校验展示进度。教师 Web 端轮询阶段、已完成与总切片数及脱敏失败原因，总数未知时只展示阶段，任务结束或离开页面后停止轮询。教师可取消等待或执行中的候选版本任务，执行者协作停止，已发出的调用仍可能计费。

## 回收与迟到结果

初始每 5 秒扫描一次，全局并发 2 个任务，每课最多 1 个。短事务认领任务，每次认领使用新的执行标识，租约 120 秒，每 30 秒续约，单次执行总预算 30 分钟。文件解析与模型调用在事务外进行，过期租约可被回收。

写入进度和最终提交时须检查本次执行资格。最终发布以短事务复核完整性、目标版本、当前向量空间以及课程与资料状态。失去租约、取消、资料删除或[归档导致候选版本失效](0009-atomic-material-version-switch-and-masked-historical-citations.md)时，迟到结果不得生效。重复认领仍可能重复产生外部调用费用。

## 重试与成本

临时网络故障、限流和服务商短暂不可用允许任务级额外重试最多 2 次，初始间隔 30 秒和 120 秒。对同一批次，任务与 [SDK 请求重试](0008-runtime-openai-client-registry-and-embedding-isolation.md)共享请求预算，尽量复用同一版本、同一切片集合与同一空间下已成功的批次。

未配置向量化模型时等待配置，认证失败停止重试并等待管理员处理。文档损坏、无法解析或全文无文字直接失败。向量维度不符时停止并报告配置异常。最终失败允许教师手动重试，沿用原资料版本。

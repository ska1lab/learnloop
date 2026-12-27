package cn.learnloop.system.ai.material.service;

/**
 * 资料永久清理扩展点（由 E06/E07 实现以清理切片、向量、引用副本并保护历史问答）。
 */
public interface MaterialPurgeHook {

    void onMaterialPurgedInTx(MaterialPurgeEvent event);
}

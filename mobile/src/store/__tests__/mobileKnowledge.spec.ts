// @vitest-environment node
import type { MobileKnowledgePointDetail, MobileKnowledgeTree } from '@/api/courseKnowledge'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import * as kpApi from '@/api/courseKnowledge'
import { createHttpError } from '@/http/tools/enum'
import { useMobileKnowledgeStore } from '@/store/mobileKnowledge'

vi.mock('@/api/courseKnowledge', () => ({
  fetchMobileKnowledgeTreeApi: vi.fn(),
  fetchMobileKnowledgeDetailApi: vi.fn(),
}))

const mockedTree = vi.mocked(kpApi.fetchMobileKnowledgeTreeApi)
const mockedDetail = vi.mocked(kpApi.fetchMobileKnowledgeDetailApi)

const treeC1: MobileKnowledgeTree = {
  courseId: '101',
  courseStatus: 'ONGOING',
  readOnly: false,
  chapterCount: 2,
  pointCount: 2,
  matchedCount: 2,
  nodes: [
    {
      id: '1',
      parentId: null,
      nodeType: 'CHAPTER',
      name: '第一章 基础',
      fullPath: '第一章 基础',
      depth: 1,
      sortOrder: 0,
      difficulty: null,
      estimatedMinutes: null,
      isKeyPoint: false,
      prerequisiteCount: 0,
      matched: false,
      children: [
        {
          id: '11',
          parentId: '1',
          nodeType: 'POINT',
          name: '索引',
          fullPath: '第一章 基础 / 索引',
          depth: 2,
          sortOrder: 0,
          difficulty: 'BASIC',
          estimatedMinutes: 20,
          isKeyPoint: false,
          prerequisiteCount: 0,
          matched: true,
          children: [],
        },
      ],
    },
    {
      id: '2',
      parentId: null,
      nodeType: 'CHAPTER',
      name: '第二章 进阶',
      fullPath: '第二章 进阶',
      depth: 1,
      sortOrder: 1,
      difficulty: null,
      estimatedMinutes: null,
      isKeyPoint: false,
      prerequisiteCount: 0,
      matched: false,
      children: [
        {
          id: '22',
          parentId: '2',
          nodeType: 'POINT',
          name: '索引',
          fullPath: '第二章 进阶 / 索引',
          depth: 2,
          sortOrder: 0,
          difficulty: 'CHALLENGE',
          estimatedMinutes: 45,
          isKeyPoint: true,
          prerequisiteCount: 1,
          matched: true,
          children: [],
        },
      ],
    },
  ],
}

const treeC2: MobileKnowledgeTree = {
  courseId: '202',
  courseStatus: 'ARCHIVED',
  readOnly: true,
  chapterCount: 0,
  pointCount: 1,
  matchedCount: 0,
  nodes: [],
}

const detailPoint: MobileKnowledgePointDetail = {
  id: '22',
  courseId: '101',
  parentId: '2',
  nodeType: 'POINT',
  name: '索引',
  fullPath: '第二章 进阶 / 索引',
  depth: 2,
  description: 'B+树索引优化',
  learningObjective: '理解聚簇索引与覆盖索引',
  difficulty: 'CHALLENGE',
  estimatedMinutes: 45,
  isKeyPoint: true,
  courseStatus: 'ONGOING',
  readOnly: false,
  prerequisites: [{ id: '11', name: '索引', fullPath: '第一章 基础 / 索引' }],
  dependents: [],
  linkedTasks: [
    {
      id: '9',
      courseId: '101',
      courseName: '数据库原理',
      className: '软件1班',
      title: '索引练习',
      taskType: 'PRACTICE',
      priority: 'NORMAL',
      requirement: 'REQUIRED',
      assignmentScope: 'REQUIRED',
      dueAt: '2026-12-28T15:59:00Z',
      completed: false,
      completedAt: null,
      firstViewedAt: null,
      lastViewedAt: null,
      progressVersion: 1,
      taskVersion: 1,
      updatedAfterPublish: false,
      latestUpdateAt: null,
      progressState: 'NOT_STARTED',
      viewed: false,
      overdue: false,
      canComplete: true,
      readOnly: false,
    },
  ],
}

describe('useMobileKnowledgeStore', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  it('prevents stale tree response from leaking across courses and auto-expands chapters on search', async () => {
    let resolveC1!: (val: MobileKnowledgeTree) => void
    mockedTree
      .mockImplementationOnce(() => new Promise((resolve) => {
        resolveC1 = resolve
      }))
      .mockResolvedValueOnce(treeC2)

    const store = useMobileKnowledgeStore()
    const pC1 = store.loadTree('101')
    await store.loadTree('202')
    expect(store.tree?.courseId).toBe('202')
    expect(store.tree?.readOnly).toBe(true)

    resolveC1(treeC1)
    await pC1
    expect(store.tree?.courseId).toBe('202')

    mockedTree.mockResolvedValueOnce(treeC1)
    await store.loadTree('101', '索引')
    expect(store.tree?.matchedCount).toBe(2)
    expect(store.expandedIds.has('1')).toBe(true)
    expect(store.expandedIds.has('2')).toBe(true)
  })

  it('handles 403 and 200302 without losing session state', async () => {
    mockedDetail.mockResolvedValueOnce(detailPoint)
    const store = useMobileKnowledgeStore()
    const loaded = await store.loadDetail('101', '22')
    expect(loaded?.fullPath).toBe('第二章 进阶 / 索引')
    expect(store.currentDetail?.prerequisites).toHaveLength(1)
    expect(store.currentDetail?.linkedTasks).toHaveLength(1)
    expect(store.currentDetail?.linkedTasks[0].completed).toBe(false)

    // 从任务详情返回后刷新知识点，关联任务完成状态同步更新
    mockedDetail.mockResolvedValueOnce({
      ...detailPoint,
      linkedTasks: [
        {
          ...detailPoint.linkedTasks[0],
          completed: true,
          completedAt: '2026-12-28T09:00:00Z',
          progressState: 'COMPLETED',
          progressVersion: 2,
          viewed: true,
        },
      ],
    })
    await store.loadDetail('101', '22')
    expect(store.currentDetail?.linkedTasks[0].completed).toBe(true)
    expect(store.currentDetail?.linkedTasks[0].progressState).toBe('COMPLETED')

    mockedDetail.mockRejectedValueOnce(createHttpError({
      type: 'http',
      statusCode: 403,
      code: 403,
      message: '无权访问',
    }))
    await store.loadDetail('202', '999')
    expect(store.detailErrorType).toBe('forbidden')
    expect(store.currentDetail).toBeNull()

    mockedDetail.mockRejectedValueOnce(createHttpError({
      type: 'business',
      statusCode: 200,
      code: 200302,
      message: '知识点不存在或已停用',
    }))
    await store.loadDetail('101', '55')
    expect(store.detailErrorType).toBe('unavailable')
  })
})

import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import {
  createKnowledgePointApi,
  deleteKnowledgePointApi,
  fetchKnowledgePointDetailApi,
  fetchKnowledgeTreeApi,
  moveKnowledgePointApi,
  updateKnowledgePointApi,
  updateKnowledgePointPrerequisitesApi,
  updateKnowledgePointStatusApi,
} from '@/api/courseKnowledge'
import { ROUTE_NAMES } from '@/config/pages'
import { useAuthStore } from '@/stores/auth'
import { useCourseContextStore } from '@/stores/courseContext'
import { COURSE_VERSION_CONFLICT_CODE, type CourseDetail } from '@/types/course'
import {
  canMoveNodeToParent,
  KNOWLEDGE_POINT_STRUCTURE_CONFLICT_CODE,
  type KnowledgePointDetail,
  type KnowledgeTree,
  type KnowledgeTreeNode,
} from '@/types/courseKnowledge'
import { ApiError } from '@/utils/request'
import CourseKnowledgeView from '@/views/courses/CourseKnowledgeView.vue'

vi.mock('@/api/courseKnowledge', () => ({
  fetchKnowledgeTreeApi: vi.fn(),
  fetchKnowledgePointDetailApi: vi.fn(),
  createKnowledgePointApi: vi.fn(),
  updateKnowledgePointApi: vi.fn(),
  moveKnowledgePointApi: vi.fn(),
  updateKnowledgePointPrerequisitesApi: vi.fn(),
  updateKnowledgePointStatusApi: vi.fn(),
  deleteKnowledgePointApi: vi.fn(),
  downloadKnowledgeImportTemplateApi: vi.fn(),
  previewKnowledgeImportApi: vi.fn(),
  confirmKnowledgeImportApi: vi.fn(),
}))

const mockedFetchTree = vi.mocked(fetchKnowledgeTreeApi)
const mockedFetchDetail = vi.mocked(fetchKnowledgePointDetailApi)
const mockedCreate = vi.mocked(createKnowledgePointApi)
const mockedUpdate = vi.mocked(updateKnowledgePointApi)
const mockedMove = vi.mocked(moveKnowledgePointApi)
const mockedUpdatePrereqs = vi.mocked(updateKnowledgePointPrerequisitesApi)
const mockedUpdateStatus = vi.mocked(updateKnowledgePointStatusApi)
const mockedDelete = vi.mocked(deleteKnowledgePointApi)

const ALL_KP_PERMS = [
  'course:course:query',
  'course:knowledge:list',
  'course:knowledge:query',
  'course:knowledge:create',
  'course:knowledge:update',
  'course:knowledge:move',
  'course:knowledge:prerequisite',
  'course:knowledge:status',
  'course:knowledge:delete',
  'course:knowledge:import',
]

function makeCourse(overrides?: Partial<CourseDetail>): CourseDetail {
  return {
    id: '101',
    courseNo: 'LL-2026-001',
    name: '数据库原理',
    className: '软件1班',
    academicYear: 2026,
    term: 'FIRST',
    coverKey: 'preset-emerald',
    startDate: '2026-09-01',
    endDate: '2027-01-15',
    owner: { userId: '2', realName: '张老师', username: 'T10001' },
    status: 'ONGOING',
    version: 2,
    myCourseRole: 'OWNER',
    studentCount: 30,
    teacherCount: 2,
    dateReminder: null,
    allowedActions: { edit: true, open: false, archive: true, restore: false, delete: false },
    updateTime: '2026-12-20T08:00:00Z',
    description: null,
    objective: null,
    openedAt: '2026-09-01T00:00:00Z',
    archivedAt: null,
    createTime: '2026-08-20T00:00:00Z',
    lifecycleHistory: [],
    ...overrides,
  }
}

function makeSampleTree(writable = true): KnowledgeTree {
  const p2: KnowledgeTreeNode = {
    id: '12',
    parentId: '10',
    nodeType: 'POINT',
    name: '多表连接',
    fullPath: '第一章 SQL 基础 / 多表连接',
    depth: 2,
    sortOrder: 1,
    status: 'ACTIVE',
    difficulty: 'INTERMEDIATE',
    estimatedMinutes: 40,
    isKeyPoint: true,
    prerequisiteCount: 1,
    version: 1,
    matched: false,
    children: [],
  }
  const p1: KnowledgeTreeNode = {
    id: '11',
    parentId: '10',
    nodeType: 'POINT',
    name: '基础查询',
    fullPath: '第一章 SQL 基础 / 基础查询',
    depth: 2,
    sortOrder: 0,
    status: 'ACTIVE',
    difficulty: 'BASIC',
    estimatedMinutes: 25,
    isKeyPoint: false,
    prerequisiteCount: 0,
    version: 1,
    matched: false,
    children: [],
  }
  const ch1: KnowledgeTreeNode = {
    id: '10',
    parentId: null,
    nodeType: 'CHAPTER',
    name: '第一章 SQL 基础',
    fullPath: '第一章 SQL 基础',
    depth: 1,
    sortOrder: 0,
    status: 'ACTIVE',
    difficulty: null,
    estimatedMinutes: null,
    isKeyPoint: false,
    prerequisiteCount: 0,
    version: 1,
    matched: false,
    children: [p1, p2],
  }
  const rootPoint: KnowledgeTreeNode = {
    id: '13',
    parentId: null,
    nodeType: 'POINT',
    name: '根层概览点',
    fullPath: '根层概览点',
    depth: 1,
    sortOrder: 1,
    status: 'ACTIVE',
    difficulty: null,
    estimatedMinutes: null,
    isKeyPoint: false,
    prerequisiteCount: 0,
    version: 1,
    matched: false,
    children: [],
  }
  return {
    courseId: '101',
    courseStatus: writable ? 'ONGOING' : 'ARCHIVED',
    writable,
    totalCount: 4,
    chapterCount: 1,
    pointCount: 3,
    archivedCount: 1,
    matchedCount: 0,
    nodes: [ch1, rootPoint],
  }
}

function makeDetail(overrides?: Partial<KnowledgePointDetail>): KnowledgePointDetail {
  return {
    id: '12',
    courseId: '101',
    parentId: '10',
    nodeType: 'POINT',
    name: '多表连接',
    fullPath: '第一章 SQL 基础 / 多表连接',
    depth: 2,
    description: '内连接与外连接',
    learningObjective: '掌握多表连接写法',
    difficulty: 'INTERMEDIATE',
    estimatedMinutes: 40,
    isKeyPoint: true,
    sortOrder: 1,
    status: 'ACTIVE',
    version: 1,
    createTime: '2026-12-01T00:00:00Z',
    updateTime: '2026-12-02T00:00:00Z',
    prerequisites: [
      { id: '11', name: '基础查询', fullPath: '第一章 SQL 基础 / 基础查询', status: 'ACTIVE' },
    ],
    dependents: [],
    linkedTasks: [],
    capabilities: { tasksReady: false },
    allowedActions: {
      edit: true,
      move: true,
      editPrerequisites: true,
      archive: true,
      restore: false,
      delete: false,
    },
    deleteBlockedReason: '该知识点存在前置或后继依赖关系，请先解除关联或改为停用',
    ...overrides,
  }
}

async function flushAsync() {
  for (let i = 0; i < 6; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
  await new Promise((resolve) => setTimeout(resolve, 0))
  await nextTick()
}

function setInputValue(el: HTMLInputElement | HTMLTextAreaElement, value: string) {
  el.value = value
  el.dispatchEvent(new Event('input', { bubbles: true }))
}

describe('CourseKnowledgeView', () => {
  let app: App | null = null
  let container: HTMLDivElement | null = null

  beforeEach(() => {
    vi.clearAllMocks()
    container = document.createElement('div')
    document.body.appendChild(container)
  })

  afterEach(() => {
    app?.unmount()
    app = null
    container?.remove()
    container = null
    document.body.innerHTML = ''
  })

  async function mountView(course: CourseDetail = makeCourse(), permissions = ALL_KP_PERMS) {
    const pinia = createPinia()
    setActivePinia(pinia)
    const auth = useAuthStore()
    auth.setSession('tok', {
      id: '2',
      username: 'T10001',
      realName: '张老师',
      displayName: '张老师',
      role: 'teacher',
      userType: 'teacher',
      roles: ['teacher'],
      permissions,
    })
    const context = useCourseContextStore()
    context.setCourse(course)

    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        {
          path: '/courses/:courseId/knowledge',
          name: ROUTE_NAMES.courseKnowledge,
          component: CourseKnowledgeView,
        },
      ],
    })
    await router.push(`/courses/${course.id}/knowledge`)

    app = createApp(CourseKnowledgeView)
    app.use(pinia)
    app.use(router)
    app.mount(container!)
    await flushAsync()
    return { context, router }
  }

  it('validates client-side move rules matching 3-level & chapter-at-level-2 constraints', () => {
    const p3: KnowledgeTreeNode = {
      id: '3',
      parentId: '2',
      nodeType: 'POINT',
      name: '三级点',
      fullPath: 'A / B / 三级点',
      depth: 3,
      sortOrder: 0,
      status: 'ACTIVE',
      difficulty: null,
      estimatedMinutes: null,
      isKeyPoint: false,
      prerequisiteCount: 0,
      version: 1,
      matched: false,
      children: [],
    }
    const ch2: KnowledgeTreeNode = {
      ...p3,
      id: '2',
      parentId: '1',
      nodeType: 'CHAPTER',
      name: '二级章',
      depth: 2,
      children: [p3],
    }
    const ch1: KnowledgeTreeNode = {
      ...p3,
      id: '1',
      parentId: null,
      nodeType: 'CHAPTER',
      name: '一级章',
      depth: 1,
      children: [ch2],
    }
    const emptyCh: KnowledgeTreeNode = {
      ...p3,
      id: '4',
      parentId: null,
      nodeType: 'CHAPTER',
      name: '空章',
      depth: 1,
      children: [],
    }

    expect(canMoveNodeToParent(ch1, ch2)).toBe(false) // descendant cycle
    expect(canMoveNodeToParent(emptyCh, ch2)).toBe(false) // chapter cannot sit at level 3
    expect(canMoveNodeToParent(emptyCh, ch1)).toBe(true) // chapter at level 2 OK
    expect(canMoveNodeToParent(p3, ch2)).toBe(true) // point at level 3 OK
    expect(canMoveNodeToParent(emptyCh, p3)).toBe(false) // point cannot be parent
  })

  it('renders tree + detail, supports narrow-screen single-column toggle and search/archived filter', async () => {
    mockedFetchTree.mockResolvedValue(makeSampleTree(true))
    mockedFetchDetail.mockResolvedValue(
      makeDetail({ id: '10', nodeType: 'CHAPTER', name: '第一章 SQL 基础' }),
    )

    await mountView()

    expect(container!.querySelector('[data-testid="knowledge-tree-list"]')).not.toBeNull()
    expect(container!.querySelector('[data-testid="kp-detail-panel"]')).not.toBeNull()

    // Select a leaf point -> switches mobilePane to detail (tree pane gets hidden lg:flex)
    mockedFetchDetail.mockResolvedValueOnce(makeDetail())
    ;(container!.querySelector('[data-testid="tree-select-12"]') as HTMLButtonElement).click()
    await flushAsync()

    expect(container!.querySelector('[data-testid="knowledge-tree-pane"]')?.className).toContain(
      'hidden lg:flex',
    )
    expect(container!.querySelector('[data-testid="kp-detail-fullpath"]')?.textContent).toContain(
      '第一章 SQL 基础 / 多表连接',
    )
    expect(
      container!.querySelector('[data-testid="kp-delete-blocked-reason"]')?.textContent,
    ).toContain('前置或后继依赖关系')

    // Click narrow-screen back button -> returns to tree pane
    ;(container!.querySelector('[data-testid="kp-detail-back-btn"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(container!.querySelector('[data-testid="knowledge-detail-pane"]')?.className).toContain(
      'hidden lg:block',
    )

    // Toggle includeArchived triggers API call with includeArchived=true
    ;(container!.querySelector('[data-testid="kp-toggle-archived"]') as HTMLInputElement).click()
    await flushAsync()
    expect(mockedFetchTree).toHaveBeenLastCalledWith(
      '101',
      { keyword: undefined, includeArchived: true },
      expect.any(AbortSignal),
    )
  })

  it('supports button reorder, prerequisite editing with cycle error handling, and archive/delete flows', async () => {
    mockedFetchTree.mockResolvedValue(makeSampleTree(true))
    mockedFetchDetail.mockResolvedValue(makeDetail())
    mockedMove.mockResolvedValue(makeDetail({ sortOrder: 0, version: 2 }))

    await mountView()

    // Move p2 ('12') up among siblings -> targetParentId='10', targetIndex=0
    ;(container!.querySelector('[data-testid="tree-move-up-12"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedMove).toHaveBeenCalledWith('101', '12', {
      version: 1,
      targetParentId: '10',
      targetIndex: 0,
    })

    // Open prerequisite editor -> backend rejects cycle 200302 -> displays error without clearing editor
    ;(container!.querySelector('[data-testid="kp-edit-prereqs-btn"]') as HTMLButtonElement).click()
    await flushAsync()
    mockedUpdatePrereqs.mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: KNOWLEDGE_POINT_STRUCTURE_CONFLICT_CODE,
        businessCode: KNOWLEDGE_POINT_STRUCTURE_CONFLICT_CODE,
        message: '前置关系存在直接或间接循环依赖',
      }),
    )
    ;(container!.querySelector('[data-testid="kp-prereq-save"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(container!.querySelector('[data-testid="kp-prereq-error"]')?.textContent).toContain(
      '循环依赖',
    )

    // Archive with two-step confirmation
    mockedUpdateStatus.mockResolvedValueOnce(
      makeDetail({
        status: 'ARCHIVED',
        version: 2,
        allowedActions: {
          edit: true,
          move: true,
          editPrerequisites: true,
          archive: false,
          restore: true,
          delete: false,
        },
      }),
    )
    ;(
      container!.querySelector('[data-testid="kp-detail-archive-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    ;(
      container!.querySelector('[data-testid="kp-confirm-submit-archive"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(mockedUpdateStatus).toHaveBeenCalledWith('101', '12', {
      version: 1,
      status: 'ARCHIVED',
    })

    // Delete unreferenced root point ('13') with two-step confirmation
    mockedFetchDetail.mockResolvedValueOnce(
      makeDetail({
        id: '13',
        parentId: null,
        name: '根层概览点',
        prerequisites: [],
        deleteBlockedReason: null,
        allowedActions: {
          edit: true,
          move: true,
          editPrerequisites: true,
          archive: true,
          restore: false,
          delete: true,
        },
      }),
    )
    ;(container!.querySelector('[data-testid="tree-select-13"]') as HTMLButtonElement).click()
    await flushAsync()
    mockedDelete.mockResolvedValueOnce({ code: 0, data: null, msg: 'ok', success: true })
    ;(container!.querySelector('[data-testid="kp-detail-delete-btn"]') as HTMLButtonElement).click()
    await flushAsync()
    ;(
      container!.querySelector('[data-testid="kp-confirm-submit-delete"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(mockedDelete).toHaveBeenCalledWith('101', '13', 1)
  })

  it('preserves local edits on 200901 version conflict and sends explicit null for cleared optional fields', async () => {
    mockedFetchTree.mockResolvedValue(makeSampleTree(true))
    mockedFetchDetail.mockResolvedValue(makeDetail())
    mockedUpdate.mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: COURSE_VERSION_CONFLICT_CODE,
        businessCode: COURSE_VERSION_CONFLICT_CODE,
        message: '版本冲突',
      }),
    )

    await mountView()

    ;(container!.querySelector('[data-testid="kp-detail-edit-btn"]') as HTMLButtonElement).click()
    await flushAsync()

    const nameInput = document.body.querySelector(
      '[data-testid="kp-name-input"]',
    ) as HTMLInputElement
    const descInput = document.body.querySelector(
      '[data-testid="kp-description-input"]',
    ) as HTMLTextAreaElement
    setInputValue(nameInput, '多表连接（本地修改）')
    setInputValue(descInput, '')
    await flushAsync()

    const form = document.body.querySelector('[data-testid="kp-form"]') as HTMLFormElement
    form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    await flushAsync()

    expect(mockedUpdate).toHaveBeenCalledWith('101', '12', {
      version: 1,
      name: '多表连接（本地修改）',
      description: null,
    })
    // Local input preserved on 200901
    expect(nameInput.value).toBe('多表连接（本地修改）')
    expect(document.body.querySelector('[data-testid="kp-form-refresh-btn"]')).not.toBeNull()
  })

  it('enforces archived course read-only UI and ignores stale responses on course switch', async () => {
    mockedFetchTree.mockResolvedValueOnce(makeSampleTree(false))
    mockedFetchDetail.mockResolvedValueOnce(
      makeDetail({
        allowedActions: {
          edit: false,
          move: false,
          editPrerequisites: false,
          archive: false,
          restore: false,
          delete: false,
        },
      }),
    )

    const { context } = await mountView(makeCourse({ status: 'ARCHIVED' }))

    expect(
      container!.querySelector('[data-testid="knowledge-archived-readonly-alert"]'),
    ).not.toBeNull()
    expect(container!.querySelector('[data-testid="kp-create-chapter-btn"]')).toBeNull()
    expect(container!.querySelector('[data-testid="kp-create-point-btn"]')).toBeNull()
    expect(container!.querySelector('[data-testid="kp-detail-edit-btn"]')).toBeNull()

    // Course switch race: slow response for course 202 vs fast response for course 303
    let resolve202!: (tree: KnowledgeTree) => void
    mockedFetchTree.mockReturnValueOnce(
      new Promise((resolve) => {
        resolve202 = resolve
      }),
    )
    context.setCourse(makeCourse({ id: '202', name: '课程B', status: 'ONGOING' }))
    await nextTick()

    const tree303: KnowledgeTree = {
      ...makeSampleTree(true),
      courseId: '303',
      nodes: [
        {
          id: '301',
          parentId: null,
          nodeType: 'POINT',
          name: '课程C专属节点',
          fullPath: '课程C专属节点',
          depth: 1,
          sortOrder: 0,
          status: 'ACTIVE',
          difficulty: null,
          estimatedMinutes: null,
          isKeyPoint: false,
          prerequisiteCount: 0,
          version: 1,
          matched: false,
          children: [],
        },
      ],
    }
    mockedFetchTree.mockResolvedValueOnce(tree303)
    mockedFetchDetail.mockResolvedValueOnce(
      makeDetail({
        id: '301',
        courseId: '303',
        parentId: null,
        name: '课程C专属节点',
        fullPath: '课程C专属节点',
        prerequisites: [],
      }),
    )
    context.setCourse(makeCourse({ id: '303', name: '课程C', status: 'ONGOING' }))
    await flushAsync()

    // Late 202 response settles -> MUST be ignored!
    resolve202({ ...makeSampleTree(true), courseId: '202' })
    await flushAsync()

    expect(container!.textContent).toContain('课程C专属节点')
    expect(container!.textContent).not.toContain('第一章 SQL 基础')
    expect(mockedCreate).not.toHaveBeenCalled()
  })

  it('maps reorder targetIndex across hidden archived siblings and keeps 200901 banner visible', async () => {
    const pA: KnowledgeTreeNode = {
      id: '21',
      parentId: '20',
      nodeType: 'POINT',
      name: '节点A',
      fullPath: '章节 / 节点A',
      depth: 2,
      sortOrder: 0,
      status: 'ACTIVE',
      difficulty: null,
      estimatedMinutes: null,
      isKeyPoint: false,
      prerequisiteCount: 0,
      version: 1,
      matched: false,
      children: [],
    }
    const pBArch: KnowledgeTreeNode = {
      ...pA,
      id: '22',
      name: '停用B',
      fullPath: '章节 / 停用B',
      sortOrder: 1,
      status: 'ARCHIVED',
    }
    const pC: KnowledgeTreeNode = {
      ...pA,
      id: '23',
      name: '节点C',
      fullPath: '章节 / 节点C',
      sortOrder: 2,
      status: 'ACTIVE',
    }
    const chVisible: KnowledgeTreeNode = {
      ...pA,
      id: '20',
      parentId: null,
      nodeType: 'CHAPTER',
      name: '章节',
      fullPath: '章节',
      depth: 1,
      children: [pA, pC],
    }
    const chFull: KnowledgeTreeNode = {
      ...chVisible,
      children: [pA, pBArch, pC],
    }
    const visibleTree: KnowledgeTree = {
      courseId: '101',
      courseStatus: 'ONGOING',
      writable: true,
      totalCount: 4,
      chapterCount: 1,
      pointCount: 3,
      archivedCount: 1,
      matchedCount: 0,
      nodes: [chVisible],
    }
    const fullTree: KnowledgeTree = { ...visibleTree, nodes: [chFull] }

    mockedFetchTree.mockImplementation(async (_cid, params) =>
      params?.includeArchived ? fullTree : visibleTree,
    )
    mockedFetchDetail.mockResolvedValue(makeDetail({ id: '20', nodeType: 'CHAPTER', name: '章节' }))
    mockedMove.mockResolvedValueOnce(makeDetail({ id: '21', sortOrder: 2, version: 2 }))

    await mountView()

    // Click "下移" on pA ('21'): must move past pC ('23') using full-list index 2, NOT visible index 1!
    ;(container!.querySelector('[data-testid="tree-move-down-21"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(mockedMove).toHaveBeenCalledWith('101', '21', {
      version: 1,
      targetParentId: '20',
      targetIndex: 2,
    })

    // Move 200901 conflict must keep banner visible after tree refresh!
    mockedMove.mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: COURSE_VERSION_CONFLICT_CODE,
        businessCode: COURSE_VERSION_CONFLICT_CODE,
        message: '目录版本冲突，请核对',
      }),
    )
    ;(container!.querySelector('[data-testid="tree-move-down-21"]') as HTMLButtonElement).click()
    await flushAsync()
    expect(
      container!.querySelector('[data-testid="knowledge-banner-error"]')?.textContent,
    ).toContain('目录版本冲突')
  })

  it('shows accurate all-archived empty state and lets user rebase version on 200901 edit conflict', async () => {
    const allArchivedTree: KnowledgeTree = {
      courseId: '101',
      courseStatus: 'ONGOING',
      writable: true,
      totalCount: 2,
      chapterCount: 0,
      pointCount: 2,
      archivedCount: 2,
      matchedCount: 0,
      nodes: [],
    }
    mockedFetchTree.mockResolvedValueOnce(allArchivedTree)
    mockedFetchTree.mockResolvedValueOnce(makeSampleTree(true))
    mockedFetchDetail.mockResolvedValueOnce(makeDetail())

    await mountView()
    expect(container!.querySelector('[data-testid="knowledge-tree-all-archived"]')).not.toBeNull()
    expect(container!.querySelector('[data-testid="knowledge-tree-empty"]')).toBeNull()

    // Clicking quick show-archived button loads tree with includeArchived=true
    ;(
      container!.querySelector('[data-testid="kp-show-archived-quick-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(container!.querySelector('[data-testid="knowledge-tree-list"]')).not.toBeNull()

    // Trigger 200901 on edit -> refresh -> rebase version -> resubmit succeeds with v2!
    mockedUpdate.mockRejectedValueOnce(
      new ApiError({
        kind: 'business',
        code: COURSE_VERSION_CONFLICT_CODE,
        businessCode: COURSE_VERSION_CONFLICT_CODE,
        message: '版本冲突',
      }),
    )
    mockedFetchDetail.mockResolvedValueOnce(makeDetail({ version: 2, name: '服务端新名称' }))
    mockedUpdate.mockResolvedValueOnce(makeDetail({ version: 3, name: '我的保留修改' }))
    mockedFetchTree.mockResolvedValue(makeSampleTree(true))

    ;(container!.querySelector('[data-testid="kp-detail-edit-btn"]') as HTMLButtonElement).click()
    await flushAsync()
    const nameInput = document.body.querySelector(
      '[data-testid="kp-name-input"]',
    ) as HTMLInputElement
    setInputValue(nameInput, '我的保留修改')
    await flushAsync()
    ;(document.body.querySelector('[data-testid="kp-form"]') as HTMLFormElement).dispatchEvent(
      new Event('submit', { bubbles: true, cancelable: true }),
    )
    await flushAsync()

    ;(
      document.body.querySelector('[data-testid="kp-form-refresh-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(
      document.body.querySelector('[data-testid="kp-form-latest-preview"]')?.textContent,
    ).toContain('服务端新名称')
    ;(
      document.body.querySelector('[data-testid="kp-form-rebase-version-btn"]') as HTMLButtonElement
    ).click()
    await flushAsync()
    expect(nameInput.value).toBe('我的保留修改')

    ;(document.body.querySelector('[data-testid="kp-form"]') as HTMLFormElement).dispatchEvent(
      new Event('submit', { bubbles: true, cancelable: true }),
    )
    await flushAsync()
    expect(mockedUpdate).toHaveBeenLastCalledWith('101', '12', {
      version: 2,
      name: '我的保留修改',
    })
  })
})

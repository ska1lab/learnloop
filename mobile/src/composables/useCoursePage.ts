import { onHide, onLoad, onShow, onUnload } from '@dcloudio/uni-app'
import { watch } from 'vue'
import { useRoute } from 'vue-router'

export function readId(value: unknown) {
  if (typeof value !== 'string')
    return ''
  try {
    return decodeURIComponent(value).trim()
  }
  catch {
    return ''
  }
}

export function useCoursePage(
  idKey: 'taskId' | 'pointId' | null,
  setTarget: (courseId: string, resourceId: string, query?: Record<string, unknown>) => void,
  refresh: () => void,
  clear: () => void,
  options?: { queryKeys?: readonly string[] },
) {
  let visible = false
  let backgrounded = false
  let courseId: string
  let resourceId: string
  let extraSig = ''
  // #ifdef H5
  const route = useRoute()
  const path = route.path
  // #endif

  function applyQuery(query: Record<string, unknown>) {
    const course = readId(query.courseId)
    const resource = idKey ? readId(query[idKey]) : ''
    const nextExtra = options?.queryKeys
      ? options.queryKeys.map(key => `${key}=${readId(query[key])}`).join('&')
      : ''
    if (course === courseId && resource === resourceId && nextExtra === extraSig)
      return false
    courseId = course
    resourceId = resource
    extraSig = nextExtra
    setTarget(course, resource, query)
    return true
  }
  // uni-h5 通常已将前后台切换转发到栈顶页 onShow，只补未收到 onShow 的恢复。
  function handleVisibilityChange() {
    if (document.visibilityState !== 'visible') {
      backgrounded = true
    }
    else if (visible && backgrounded) {
      backgrounded = false
      refresh()
    }
  }

  onLoad((options) => {
    applyQuery(options ?? {})
    if (typeof document !== 'undefined')
      document.addEventListener('visibilitychange', handleVisibilityChange)
  })
  onShow(() => {
    visible = true
    backgrounded = false
    // #ifdef H5
    if (route.path === path)
      applyQuery(route.query)
    // #endif
    refresh()
  })
  onHide(() => {
    visible = false
  })
  onUnload(() => {
    visible = false
    if (typeof document !== 'undefined')
      document.removeEventListener('visibilitychange', handleVisibilityChange)
    clear()
  })

  // #ifdef H5
  // 路由提交并完成页面切换后，仅处理原地改参。navigateTo 入栈时保留前页的目标。
  watch(() => route.query, (query) => {
    if (visible && !backgrounded && route.path === path && applyQuery(query))
      refresh()
  }, { flush: 'post' })
  // #endif

  return () => visible && !backgrounded
}

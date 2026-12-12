import { onMounted, onBeforeUnmount, ref, watch, type ObjectDirective } from 'vue'
import { getViewPolicy, reportPostView } from '@/api/community'

type PostIdentity = { postId: string; authorId?: number }
type Exposure = PostIdentity & { visible: boolean; timer?: ReturnType<typeof setTimeout> }

/** Observe the initial body region (up to 200px), not hot-list titles or off-screen cards. */
export function usePostViews(currentUser: () => number | undefined, paused: () => boolean) {
  const counts = ref<Record<string, number>>({})
  const unavailable = ref(false)
  const elements = new Map<HTMLElement, Exposure>()
  const attempted = new Set<string>()
  const pending = new Set<AbortController>()
  let observer: IntersectionObserver | undefined
  let dwellMillis = 0
  let generation = 0
  let disposed = false
  let day = ''
  function today() { return new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Shanghai' }).format(new Date()) }
  function clearTimer(state: Exposure) { clearTimeout(state.timer); state.timer = undefined }
  function blocked() { return disposed || !dwellMillis || document.hidden || paused() || !currentUser() }
  function schedule(element: HTMLElement, state: Exposure) {
    clearTimer(state)
    const newDay = today()
    if (newDay !== day) { day = newDay; attempted.clear() }
    const userId = currentUser()
    const key = `${userId}:${day}:${state.postId}`
    if (blocked() || !state.visible || state.authorId === userId || attempted.has(key)) return
    state.timer = setTimeout(async () => {
      state.timer = undefined
      if (blocked() || !state.visible || !element.isConnected || elements.get(element) !== state) return
      // A modal may be rendered by a parent/sibling outside our explicit paused state.
      if ([...document.querySelectorAll<HTMLElement>('.el-overlay')].some(overlay => overlay.getClientRects().length)) return
      const serial = generation
      attempted.add(key)
      const controller = new AbortController(); pending.add(controller)
      try {
        const response = await reportPostView(state.postId, controller.signal)
        if (disposed || serial !== generation || elements.get(element) !== state) return
        if (response.code !== 0 || !response.data || ['RATE_LIMITED', 'TEMPORARILY_UNAVAILABLE'].includes(response.data.reason)) {
          unavailable.value = true; return
        }
        if (response.data.viewCnt !== null) counts.value[state.postId] = response.data.viewCnt
      } catch {
        if (!disposed && serial === generation && !controller.signal.aborted) unavailable.value = true
      } finally { pending.delete(controller) }
    }, dwellMillis)
  }
  function reschedule() { elements.forEach((state, element) => schedule(element, state)) }
  async function loadPolicy() {
    try {
      const response = await getViewPolicy()
      if (disposed) return
      if (response.code !== 0 || !Number.isInteger(response.data) || response.data < 500 || response.data > 10000) throw new Error('Invalid view policy')
      dwellMillis = response.data; unavailable.value = false; reschedule()
    } catch { if (!disposed) unavailable.value = true }
  }
  async function retry() {
    unavailable.value = false; attempted.clear()
    if (!dwellMillis) await loadPolicy()
    else reschedule()
  }
  function remove(element: HTMLElement) {
    const state = elements.get(element)
    if (state) clearTimer(state)
    elements.delete(element); observer?.unobserve(element)
  }
  const directive: ObjectDirective<HTMLElement, PostIdentity> = {
    mounted(element, binding) {
      elements.set(element, { ...binding.value, visible: false })
      observer?.observe(element)
    },
    updated(element, binding) {
      const state = elements.get(element)
      if (state && (state.postId !== binding.value.postId || state.authorId !== binding.value.authorId)) {
        clearTimer(state); Object.assign(state, binding.value); schedule(element, state)
      }
    },
    unmounted: remove
  }
  watch(currentUser, () => {
    generation++; pending.forEach(controller => controller.abort()); pending.clear()
    counts.value = {}; attempted.clear(); unavailable.value = false; reschedule()
  })
  watch(paused, reschedule)
  onMounted(() => {
    if (!('IntersectionObserver' in window)) { unavailable.value = true; return }
    observer = new IntersectionObserver(entries => {
      for (const entry of entries) {
        const element = entry.target as HTMLElement
        const state = elements.get(element)
        if (state) {
          state.visible = entry.isIntersecting && entry.intersectionRatio >= 0.5
          schedule(element, state)
        }
      }
    }, { threshold: [0, 0.5, 1] })
    elements.forEach((_state, element) => observer!.observe(element))
    document.addEventListener('visibilitychange', reschedule)
    loadPolicy()
  })
  onBeforeUnmount(() => {
    disposed = true; generation++; observer?.disconnect()
    elements.forEach(clearTimer); elements.clear()
    pending.forEach(controller => controller.abort()); pending.clear()
    document.removeEventListener('visibilitychange', reschedule)
  })
  return { directive, counts, unavailable, retry }
}

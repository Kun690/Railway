import { defineStore } from 'pinia'
import { ref, watch } from 'vue'
import { communityScope, getFollowStatuses, setFollowing } from '@/api/community'
import { useUserStore } from './user'

export const useSocialStore = defineStore('social', () => {
  const user = useUserStore()
  const following = ref<Record<number, boolean>>({})
  const pending = ref<Record<number, boolean>>({})
  const busy = ref<Record<number, boolean>>({})
  const failed = ref<Record<number, boolean>>({})
  const revision = ref(0)
  let generation = 0
  let versions: Record<number, number> = {}
  watch([() => user.userInfo.id, () => user.sessionRevision, communityScope], () => {
    generation++
    versions = {}
    following.value = {}
    pending.value = {}
    busy.value = {}
    failed.value = {}
    revision.value++
  }, { flush: 'sync' })
  async function load(ids: number[], force = false) {
    if (!user.userInfo.id) return
    const targets = [...new Set(ids)].filter(id => id !== user.userInfo.id && !pending.value[id]
      && !busy.value[id] && (force || following.value[id] === undefined))
    const owner = generation
    for (let start = 0; start < targets.length; start += 50) {
      const batch = targets.slice(start, start + 50)
      const initialVersions = Object.fromEntries(batch.map(id => [id, versions[id] || 0]))
      batch.forEach(id => {
        pending.value[id] = true
        failed.value[id] = false
      })
      try {
        const result = await getFollowStatuses(batch)
        if (owner !== generation) return
        if (result.code !== 0) throw new Error(result.msg)
        batch.forEach(id => {
          if ((versions[id] || 0) === initialVersions[id]) {
            following.value[id] = !!result.data[id]
          }
        })
      } catch {
        if (owner === generation) batch.forEach(id => { failed.value[id] = true })
      } finally {
        if (owner === generation) batch.forEach(id => { pending.value[id] = false })
      }
    }
  }
  async function toggle(id: number) {
    if (busy.value[id] || following.value[id] === undefined) return
    const owner = generation
    const next = !following.value[id]
    busy.value[id] = true
    versions[id] = (versions[id] || 0) + 1
    try {
      const result = await setFollowing(id, next)
      if (owner !== generation || result.code !== 0) return
      following.value[id] = next
      revision.value++
    } finally {
      if (owner === generation) busy.value[id] = false
    }
  }
  return { following, pending, busy, failed, revision, load, toggle }
})

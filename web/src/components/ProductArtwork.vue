<script setup lang="ts">
import { computed } from 'vue'
import {
  Camera,
  Coffee,
  Gamepad2,
  Gem,
  Guitar,
  Layers,
  Package,
  Speaker,
  Watch,
} from 'lucide-vue-next'
import type { ArtworkKind } from '@/types/catalog'

const props = withDefaults(
  defineProps<{
    kind: ArtworkKind
    tone?: string
    lotNo?: string
    large?: boolean
    imageUrl?: string | null
  }>(),
  { tone: 'tone-celadon', lotNo: '', large: false, imageUrl: null },
)

const iconComponent = computed(() => {
  switch (props.kind) {
    case 'camera':
    case 'film':
      return Camera
    case 'console':
      return Gamepad2
    case 'mug':
      return Coffee
    case 'guitar':
      return Guitar
    case 'cards':
      return Layers
    case 'watch':
      return Watch
    case 'figurine':
      return Gem
    case 'speaker':
      return Speaker
    default:
      return Package
  }
})

const toneStyle = computed(() => {
  switch (props.tone) {
    case 'tone-celadon':
      return 'bg-slate-100/90 text-slate-700'
    case 'tone-sand':
      return 'bg-stone-100/90 text-stone-700'
    case 'tone-stone':
      return 'bg-zinc-100/90 text-zinc-700'
    case 'tone-rose':
      return 'bg-neutral-100/90 text-neutral-700'
    default:
      return 'bg-slate-100 text-slate-700'
  }
})
</script>

<template>
  <div
    class="relative flex items-center justify-center overflow-hidden rounded-xl border border-slate-200/80 select-none"
    :class="[
      toneStyle,
      large ? 'aspect-[16/10] w-full' : 'aspect-[4/3] w-full',
    ]"
  >
    <img
      v-if="imageUrl"
      :src="imageUrl"
      :alt="lotNo ? `拍品 ${lotNo}` : '拍品图片'"
      class="h-full w-full object-cover"
      loading="lazy"
    />
    <template v-else>
      <div
        class="pointer-events-none absolute inset-0 opacity-[0.35]"
        style="background-image: radial-gradient(#94a3b8 0.75px, transparent 0.75px); background-size: 16px 16px;"
      />
      <div
        class="relative flex items-center justify-center rounded-2xl border border-white/80 bg-white/80 shadow-xs backdrop-blur-xs"
        :class="large ? 'h-24 w-24' : 'h-14 w-14'"
      >
        <component :is="iconComponent" :size="large ? 40 : 24" :stroke-width="1.6" />
      </div>
    </template>

    <span
      v-if="lotNo"
      class="absolute top-3 left-3 rounded-md bg-white/90 px-2 py-0.5 font-mono text-[11px] font-semibold tracking-wider text-slate-700 ring-1 ring-slate-200/80 backdrop-blur-xs"
    >
      LOT {{ lotNo }}
    </span>
  </div>
</template>

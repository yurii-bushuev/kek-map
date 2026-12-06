<script setup>
// The map card of one of the bookshop demo's viewer pages, live in an iframe: on one of its tabs, in the site's theme, and as tall as the
// page says it is, so that the whole drawing shows with no scrolling inside the frame.
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useData, withBase } from 'vitepress'

const props = defineProps({
  // the page in docs/public/demo/, without its extension: bookshop, or bookshop-violation, whose model breaks a rule
  page: { type: String, default: 'bookshop' },
  // the viewer's route: map, change, or one of them with a node, such as map/shipping
  view: { type: String, default: 'map' },
  // the full screen link on the right under the frame, rather than on the left
  linkRight: { type: Boolean, default: false },
})

const { isDark } = useData()
const theme = () => (isDark.value ? 'dark' : 'light')
const page = computed(() => withBase(`/demo/${props.page}.html`))

// The iframe is created in the browser only, once the site's theme is known, so that the page opens in it.
const mounted = ref(false)
const opened = ref('light')
const height = ref(420)
const frame = ref(null)
const src = computed(() => `${page.value}?embed&theme=${opened.value}#${props.view}`)
const full = computed(() => `${page.value}?theme=${theme()}#${props.view}`)

// The embedded page posts its height whenever it changes.
function onMessage(e) {
  if (frame.value && e.source === frame.value.contentWindow && e.data && e.data.wiremap === 'height') height.value = e.data.height
}
onMounted(() => {
  window.addEventListener('message', onMessage)
  opened.value = theme()
  mounted.value = true
})
onBeforeUnmount(() => window.removeEventListener('message', onMessage))

// The site's switch changes the page's theme in place, without reloading it.
watch(isDark, () => {
  try {
    frame.value.contentDocument.documentElement.dataset.theme = theme()
  } catch (e) {
    opened.value = theme()
  }
})
</script>

<template>
  <div class="wiremap-demo" :class="{ 'link-right': linkRight }">
    <iframe v-if="mounted" ref="frame" :src="src" :style="{ height: `${height}px` }" title="The Wiremap viewer on the bookshop demo" scrolling="no"></iframe>
    <div v-else :style="{ height: `${height}px` }"></div>
    <div class="wiremap-demo-foot">
      <a class="wiremap-demo-full" :href="full" target="_blank" rel="noopener">Open full screen ↗</a>
    </div>
  </div>
</template>

<style scoped>
.wiremap-demo {
  margin: 16px 0 24px;
}

.wiremap-demo iframe {
  display: block;
  width: 100%;
  border: 1px solid var(--vp-c-divider);
  border-radius: 12px;
  background: var(--vp-c-bg-soft);
}

.wiremap-demo-full {
  display: inline-block;
  margin-top: 8px;
  font-size: 14px;
  font-weight: 500;
  color: var(--vp-c-brand-1);
}

.wiremap-demo.link-right {
  margin-top: 0;
  margin-bottom: 0;
}

.link-right .wiremap-demo-foot {
  display: flex;
  justify-content: flex-end;
}

.link-right .wiremap-demo-full {
  font-size: 13px;
  white-space: nowrap;
}

/* On a phone, the frame runs edge to edge, so that the drawing gets every pixel of the width, and the link keeps to the text's column. */
@media (max-width: 639px) {
  .wiremap-demo {
    margin-left: -24px;
    margin-right: -24px;
  }

  .wiremap-demo iframe {
    border-left: 0;
    border-right: 0;
    border-radius: 0;
  }

  .wiremap-demo-foot {
    padding: 0 24px;
  }
}
</style>

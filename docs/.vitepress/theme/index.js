import { h } from 'vue'
import DefaultTheme from 'vitepress/theme'
import './custom.css'
import WiremapDemo from './WiremapDemo.vue'

export default {
  extends: DefaultTheme,
  enhanceApp({ app }) {
    app.component('WiremapDemo', WiremapDemo)
  },
  Layout: () =>
    h(DefaultTheme.Layout, null, {
      // The live demo, under the features.
      'home-features-after': () =>
        h('section', { class: 'home-demo' }, [
          h('div', { class: 'container' }, [
            h(WiremapDemo, { view: 'map', linkRight: true }),
          ]),
        ]),
    }),
}

import { defineConfig } from 'vitepress'

export default defineConfig({
  base: '/wiremap/',
  title: "Wiremap",
  description: "Track your architecture: a map of your system and how it evolves, maintained by an agent.",
  head: [
    ['link', { rel: 'icon', type: 'image/svg+xml', href: '/wiremap/favicon.svg' }],
    ['meta', { property: 'og:type', content: 'website' }],
    ['meta', { property: 'og:url', content: 'https://ghostdogpr.github.io/wiremap/' }],
    ['meta', { property: 'og:title', content: 'Wiremap' }],
    ['meta', { property: 'og:description', content: "Track your architecture: a map of your system and how it evolves, maintained by an agent." }],
    ['meta', { property: 'og:image', content: 'https://ghostdogpr.github.io/wiremap/og.png' }],
    ['meta', { property: 'og:image:width', content: '1200' }],
    ['meta', { property: 'og:image:height', content: '630' }],
    ['meta', { property: 'og:image:alt', content: 'Wiremap logo (three nodes wired together) above the title Wiremap: Track your architecture, maintained by an agent' }],
    ['meta', { name: 'twitter:card', content: 'summary_large_image' }],
    ['script', { defer: '', src: 'https://cloud.umami.is/script.js', 'data-website-id': '2ba71608-2c44-4547-804e-ed78f3a41ad1' }]
  ],

  themeConfig: {
    nav: [
      { text: 'Guide', link: '/guide/introduction', activeMatch: '/guide/' },
      { text: 'Reference', link: '/reference/format', activeMatch: '/reference/' },
      { text: 'About', link: '/about' },
    ],

    logo: '/wiremap.svg',

    sidebar: [
      {
        text: 'Guide',
        items: [
          { text: 'Introduction', link: '/guide/introduction' },
          { text: 'Install', link: '/guide/install' },
          { text: 'Your first model', link: '/guide/first-model' },
          { text: 'Track changes', link: '/guide/changes' },
          { text: 'Enforce rules', link: '/guide/rules' },
          { text: 'Examples', link: '/guide/examples' },
        ]
      },
      {
        text: 'Reference',
        items: [
          { text: 'Model specification', link: '/reference/format' },
          { text: 'CLI usage', link: '/reference/cli' },
        ]
      }
    ],

    outline: [2, 3],

    socialLinks: [
      { icon: 'github', link: 'https://github.com/ghostdogpr/wiremap' }
    ],

    search: {
      provider: 'local'
    }
  }
})

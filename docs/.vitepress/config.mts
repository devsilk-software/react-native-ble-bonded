import { defineConfig } from 'vitepress'

export default defineConfig({
  title: 'Bonded',
  description: 'Bluetooth Low Energy for React Native, built for connections that stay up.',
  base: '/react-native-ble-bonded/',
  cleanUrls: true,
  // Contributors and their agents read these in the repo; the site is for apps using Bonded.
  srcExclude: ['architecture.md', 'decisions.md', 'behaviours.md', 'agents/**'],
  lastUpdated: true,
  sitemap: { hostname: 'https://devsilk-software.github.io/react-native-ble-bonded/' },
  head: [
    ['link', { rel: 'icon', type: 'image/svg+xml', href: '/react-native-ble-bonded/favicon.svg' }],
    ['meta', { property: 'og:type', content: 'website' }],
    ['meta', { property: 'og:site_name', content: 'Bonded' }],
    ['meta', { name: 'twitter:card', content: 'summary' }],
  ],
  transformPageData(pageData) {
    pageData.frontmatter.head ??= []
    pageData.frontmatter.head.push(
      ['meta', { property: 'og:title', content: pageData.frontmatter.title ?? pageData.title }],
      ['meta', { property: 'og:description', content: pageData.frontmatter.description ?? pageData.description }]
    )
  },
  themeConfig: {
    logo: { light: '/logo.svg', dark: '/logo-dark.svg', alt: '' },
    nav: [
      { text: 'Docs', link: '/guide/install' },
      { text: 'Glossary', link: '/glossary' },
    ],
    sidebar: [
      {
        text: 'Guide',
        items: [
          { text: 'Install', link: '/guide/install' },
          { text: 'Expo (experimental)', link: '/guide/expo' },
          { text: 'Getting started', link: '/guide/getting-started' },
          { text: 'Using Bonded', link: '/guide/usage' },
          { text: 'In the background', link: '/guide/background' },
          { text: "What's in it", link: '/guide/status' },
          { text: 'Migrating from ble-plx', link: '/guide/migrating-from-ble-plx' },
          { text: 'Migrating from ble-manager', link: '/guide/migrating-from-ble-manager' },
        ],
      },
      { text: 'Reference', items: [{ text: 'Glossary', link: '/glossary' }] },
    ],
    search: { provider: 'local' },
    socialLinks: [{ icon: 'github', link: 'https://github.com/devsilk-software/react-native-ble-bonded' }],
    footer: {
      message: 'MIT licensed. Maintained by Albert Liberski.',
      copyright: 'Made by <a href="https://devsilk.com">Devsilk</a>',
    },
    editLink: {
      pattern: 'https://github.com/devsilk-software/react-native-ble-bonded/edit/master/docs/:path',
      text: 'Edit this page on GitHub',
    },
  },
})

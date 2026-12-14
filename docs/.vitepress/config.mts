import { defineConfig } from 'vitepress'

export default defineConfig({
  title: 'Bonded',
  description: 'Bluetooth Low Energy for React Native, built for connections that stay up.',
  base: '/react-native-ble-bonded/',
  cleanUrls: true,
  lastUpdated: true,
  themeConfig: {
    nav: [
      { text: 'Guide', link: '/guide/install' },
      { text: 'Glossary', link: '/glossary' },
      { text: 'Contributing', link: '/contributing' },
    ],
    sidebar: [
      {
        text: 'Guide',
        items: [
          { text: 'Install', link: '/guide/install' },
          { text: 'Getting started', link: '/guide/getting-started' },
          { text: 'Using Bonded', link: '/guide/usage' },
          { text: 'In the background', link: '/guide/background' },
          { text: "What's in it", link: '/guide/status' },
          { text: 'Migrating from ble-plx', link: '/guide/migrating-from-ble-plx' },
          { text: 'Migrating from ble-manager', link: '/guide/migrating-from-ble-manager' },
        ],
      },
      { text: 'Reference', items: [{ text: 'Glossary', link: '/glossary' }] },
      {
        text: 'Contributing',
        items: [
          { text: 'Developing', link: '/contributing' },
          { text: 'Architecture', link: '/architecture' },
          { text: 'Decisions', link: '/decisions' },
          { text: 'Behaviours', link: '/behaviours' },
        ],
      },
    ],
    search: { provider: 'local' },
    socialLinks: [{ icon: 'github', link: 'https://github.com/devsilk-software/react-native-ble-bonded' }],
    editLink: {
      pattern: 'https://github.com/devsilk-software/react-native-ble-bonded/edit/master/docs/:path',
      text: 'Edit this page on GitHub',
    },
  },
})

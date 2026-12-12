try {
  if (localStorage.getItem('klx.theme') === 'light') {
    document.documentElement.dataset.theme = 'light'
    document.querySelector('meta[name="theme-color"]').content = '#f2f7fa'
  }
} catch {
  // The document defaults to dark when browser storage is unavailable.
}

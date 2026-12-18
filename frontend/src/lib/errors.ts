/** Yeni sürüm yayınlandıktan sonra eski sekme artık var olmayan bir kod parçasını istediğinde oluşur. */
export function isStaleBundleError(error: unknown): boolean {
  const message = error instanceof Error ? error.message : String(error)
  return /dynamically imported module|Importing a module script failed|ChunkLoadError|Loading chunk/i.test(message)
}

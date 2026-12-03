# Chune brand asset

The approved Chune artwork is the user-supplied square logo, not a redraw. The repository keeps a single optimized 768 × 768 WebP (`app/src/main/res/drawable-nodpi/chune_brand_logo.webp`, ~52 KB) for the studio header and documentation. The adaptive launcher icon uses a second transparent-padded WebP variant so its wordmark and mark remain within Android's launcher safe area. Notification small icons intentionally retain the monochrome vector: Android expects a simple single-color status glyph there, not a full-color logo.

Keep the source artwork's dark navy / magenta / silver palette and preserve the wordmark proportions when resizing. The header crops to a rounded square; documentation uses the full square. When adding new brand placements, reference these shared assets instead of embedding duplicate copies.

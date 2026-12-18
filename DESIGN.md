# AI Pulse Design System (`DESIGN.md`)

## 1. Visual Tone
**Editorial Paper & Ink** — calm, readable newsroom typography paired with disciplined tabular benchmarks. No Tailwind blue-slate templates, no neon gradients, no stacked rounded card walls, and no rainbow badge clutter.

## 2. Color Tokens (Centralized in `ThemePalette.java` & `res/values/colors.xml`)
| Token | Light | Dark | Role |
| :--- | :--- | :--- | :--- |
| `bg` / `surface` / `navBg` | `#FAF8F4` | `#131210` | Warm paper / charcoal ink canvas |
| `surfaceElevated` | `#FFFFFF` | `#1B1916` | Styled modal dialogs |
| `surfaceAlt` | `#EFECE4` | `#22201C` | Search field & quiet toggle fill |
| `border` / `borderStrong` | `#E4DFD5` / `#C9C2B5` | `#2A2722` / `#3F3A32` | Hairline rules & masthead rule |
| `textMain` / `textSub` / `textMuted` | `#171614` / `#4D4942` / `#6F6A61` | `#F2EFE9` / `#BDB7AC` / `#857F74` | Ink hierarchy |
| `accent` / `accentSoft` / `accentText` | `#B8432E` / `#F5E6E2` / `#9E3623` | `#DF6B52` / `#2F1D18` / `#EA8A74` | Single vermilion accent |
| `inkActiveBg` / `inkActiveFg` | `#171614` / `#FAF8F4` | `#F2EFE9` / `#131210` | Selected filter & primary CTA |
| `green` / `amber` / `red` | `#2F6F4E` / `#9A6318` / `#A63434` | `#6FAF8B` / `#D4A154` / `#D97777` | Status only (low saturation) |

## 3. Typography & Layout Rules
- **Masthead**: `Typeface.SERIF` bold `22sp` (`-0.02` tracking) with `6dp` live source-status dot and `tnum` timestamp.
- **Numerals**: Apply `setFontFeatureSettings("tnum")` on ranks, scores, counts, and timestamps.
- **Card-Free Hierarchy**: Use open canvas, `16dp` horizontal gutters, `0.75dp` inset hairline dividers, and lead-story typographic scale (`18.5sp` lead vs `16sp` item) instead of boxed cards.
- **Navigation & Filters**: Bottom navigation uses minimal `20dp` monochrome `VectorDrawable`s + `2dp` top indicator; category/board strips use `2dp` underline tabs; vendor/context toggles are borderless text or soft `6dp` ink pills.
- **Dialogs**: Theme-aware `AlertDialog` (`Theme_Material_Dialog_Alert` / `Theme_Material_Light_Dialog_Alert`) with `surfaceElevated` `InsetDrawable` background, `accentText` buttons, and screen-capped scroll area.

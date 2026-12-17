# Glass UI (v1.2.0) — short design

**Ask (user, 2026-12-17):** "improve the UI, using professional skills, i want a nice transparent like ui as apple. same for the widget. take inspiration from photos. dont blindly do it." Approved design: "yes, run with it, find photos online".

**References studied** (apple.com/newsroom, *Apple introduces a delightful and elegant new software design*, June 2025): Apple Music floating tab bar, Photos library, Lock Screen glass clock, macOS desktop widgets (clear look / dark tint).

What we take, and what we deliberately do not:
- Glass is a **controls layer** that floats above content (tab bar, bars, buttons); content itself is not glass. → Real blur only on the floating tab bar and the status-bar strip, where content scrolls underneath. Cards get a light translucent fill + hairline highlight, no blur (blurring a smooth backdrop is invisible and costs GPU).
- Floating **capsule tab bar**, selected tab in a lighter pill. → Search / Nearby / Settings in a floating glass capsule; no separate round button (Odhod has no global action that needs one).
- **Specular hairline edge**, brighter at the top. → 1 dp gradient border on glass surfaces.
- **Large bold titles** with a small subtitle. → 34 sp titles that scroll with the content on the three tab screens; pushed screens (results, trip, station picker) keep a compact, transparent top bar.
- Glass picks up colour from what is behind it. → A soft gradient backdrop with three blurred colour glows derived from the current colour scheme (so wallpaper colours still harmonise). **Static**, not animated: a constantly redrawing full-screen backdrop under a live blur would drain the battery of an app used on the go.
- **Black theme** stays pure black for OLED: no glows, glass surfaces are a faint white tint.
- Desktop widgets are tinted see-through panels. → New widget look **Glass** (default for new widgets): translucent tint following the phone's light/dark mode, hairline border, top sheen. Android cannot blur the wallpaper behind a widget; we say so in the code, not fake it. Existing widgets keep their look.

**Also fixed:** the status-bar inset was applied twice (titles sat too low); the swipe-to-delete red background could show around a resting favourite card.

**Constraints:** no Arriva turquoise (hue 160–200°); all strings EN + SL; no invented data; Android 8+ (blur on 12+, translucent tint below); Haze 1.7.3 (Apache 2.0), the stable Compose backdrop-blur library.

**Non-goals:** collapsing toolbars, animated refraction, new features, map overlay redesign beyond the shared chrome.

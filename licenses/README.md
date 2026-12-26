# Third-party software in the APK

| Component | Licence |
|---|---|
| [sora-editor](https://github.com/Rosemoe/sora-editor) 0.24.7, code editor view, used unmodified as a Maven dependency | LGPL 2.1 or later, [text](sora-editor-LGPL-2.1.txt) |
| [Chaquopy](https://github.com/chaquo/chaquopy) 17.2.0, Python on Android | MIT, text in its repository |
| [CPython](https://docs.python.org/3.10/license.html) 3.10 | PSF License |
| NumPy, SciPy, pandas, SymPy, mpmath, contourpy, cycler, kiwisolver, python-dateutil | BSD |
| Matplotlib | Matplotlib licence, based on the PSF one |
| fontTools, pyparsing, pytz, six | MIT |
| Pillow | MIT-CMU |
| packaging | Apache 2.0 or BSD |
| AndroidX, Jetpack Compose, Room, Kotlin, kotlinx.coroutines | Apache 2.0 |
| JetBrains Mono | [SIL Open Font License 1.1](JetBrainsMono-OFL.txt) |
| bluetooth-numbers and bleak, tables of names | MIT, [1](bluetooth-numbers-MIT.txt) and [2](bleak-MIT.txt) |

The Python packages carry their own licence files in their `dist-info` folders inside the APK. The versions are in `python/requirements.txt`; the app lists what it really contains in **Code → Guide → Python environment**.

To replace the LGPL library with a modified one, change `soraEditor` in `gradle/libs.versions.toml` or add your build as a local dependency, then build the app as described in the main README.

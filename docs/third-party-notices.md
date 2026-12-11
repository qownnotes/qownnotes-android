# Third-party notices

## JLaTeXMath Android 0.2.0

QOwnNotes Mobile uses the unmodified `ru.noties:jlatexmath-android:0.2.0` library for
offline math typesetting. The library’s [release license][license] grants GPL version 2
or later with an exception for linking independent modules. The Maven POM only names
GPL version 2, so the dependency license check records an exception for this exact version.

- [Source for the shipped version][source]
- [GNU GPL version 2 text distributed by upstream][copying]
- The library bundles Computer Modern fonts under the Knuth license, AMS and Euler fonts
  under the SIL Open Font License, public-domain St Mary Road and Ralph Smith’s Formal
  Script fonts, and a separately licensed `dsrom` font. The AAR carries the font notices
  under `assets/org/scilab/forge/jlatexmath/fonts/licences/`. The optional GPLv2 Greek
  font files listed in the upstream license are not in this AAR.

[license]: https://github.com/noties/jlatexmath-android/blob/v0.2.0/LICENSE
[source]: https://github.com/noties/jlatexmath-android/tree/v0.2.0
[copying]: https://github.com/noties/jlatexmath-android/blob/v0.2.0/COPYING

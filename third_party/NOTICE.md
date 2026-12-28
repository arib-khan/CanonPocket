# Third-party source

This project is distributed under GNU GPL v3 or later, including the driver adaptations, to comply with the incorporated upstream GPL code. See LICENSE.

Source: https://github.com/agalakhov/captdriver (project default/master branch, retrieved for this port). Original source headers retained.
- Alexey Galakhov (2013), Alexei Gordeev (2016), and contributors listed in AUTHORS.
- hiscoa-compress.c blob 4ed1f223a8355523632f3131f686bac84aa28af1
- hiscoa-common.c blob 318bbc1ef4c65c09c4a2106dd2ceafc364ae6bc9
- prn_lbp2900.c blob ba6b7ac47701d2425d9088934cf291a5f34569ae
- capt-command.c blob 502c143dac8004c94d00c375a3f8bb991235bcd2
- capt-status.c blob 6a11c34063d6a1dc90c1b12a80a34a30b85b3f0f

Original driver files and SPECS are retained in reference/ so the Android adaptations can be audited. The Linux/CUPS files are reference source, not linked into the Android executable. The built alpha incorporates the Kotlin adaptation, and optionally supports native C through JNI. Kotlin stdlib is Apache-2.0; the standard Kotlin runtime is bundled by the build. No proprietary Canon binaries, firmware, or desktop drivers are redistributed. Canon and LBP model names are used descriptively, without suggesting endorsement.

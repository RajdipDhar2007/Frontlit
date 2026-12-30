# Security policy

## Supported versions

| Version | Security fixes |
| --- | --- |
| [Latest release](https://github.com/RajdipDhar2007/Frontlit/releases/latest) | Yes |
| Anything older | No, please update |

Frontlit has no internet access, so it can't tell you about updates. Check the releases page now and then.

## Report a vulnerability

**Please don't open a public issue.** Use GitHub's private form instead: **[Report a vulnerability](https://github.com/RajdipDhar2007/Frontlit/security/advisories/new)**. You need a GitHub account, and the report stays private.

No account? Email the maintainer, [Rajdip Dhar](https://github.com/RajdipDhar2007), at the address on their GitHub profile.

Either way, include:

- what you found and what someone could do with it
- the steps to reproduce it
- the Frontlit version, Android version and phone model
- a sample file or proof of concept, if you have one

Please don't send photos of other people. You will be credited when the fix is released, unless you would rather not be.

## What matters most here

Frontlit handles photos of faces, so these are the most serious:

- another app getting at photos, clips or settings through Frontlit
- anything that lets photos or face data leave the phone without you choosing to share them
- the camera running when it shouldn't
- location or other private details ending up in a saved photo
- a problem in a bundled library that affects Frontlit

Problems that need a rooted or already compromised phone are out of scope.

## How the app protects you

- It asks for one permission you can see: the camera. It never asks for the internet, the microphone or your location.
- A test checks that no library has added internet access.
- Faces are found on the phone, only while needed, and never stored.

The [privacy policy](PRIVACY.md) has the full list.

Only install Frontlit from this repository's [releases page](https://github.com/RajdipDhar2007/Frontlit/releases). An APK from anywhere else may have been changed.

# Reference layout fixtures

These seven small text files are copied byte-for-byte from the user-supplied reference APK under `DataApp`:

- `layouts/arabic.txt`, `layouts/qwerty.txt`, `layouts/symbols.txt`, `layouts/symbols_arabic.txt`, and `layouts/symbols_shifted.txt`
- `language_key_texts/ar.txt` and `language_key_texts/en.txt`

They let JVM tests compare the app's complete primary rows and popup tables with the reference instead of maintaining a second hand-written approximation. Currency placeholders are resolved by `CurrencyPolicyTest`; constructor defaults are reproduced explicitly in `ReferenceAssetParityTest`.

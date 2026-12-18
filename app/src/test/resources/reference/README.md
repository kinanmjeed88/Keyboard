# Reference layout fixtures

These seven small text files are copied byte-for-byte from the user-supplied reference APK under `DataApp`:

- `layouts/arabic.txt`, `layouts/qwerty.txt`, `layouts/symbols.txt`, `layouts/symbols_arabic.txt`, and `layouts/symbols_shifted.txt`
- `language_key_texts/ar.txt` and `language_key_texts/en.txt`

They let JVM tests compare the app's complete primary rows and popup tables with the reference instead of maintaining a second hand-written approximation. Currency placeholders are resolved by `CurrencyPolicyTest`; constructor defaults are reproduced explicitly in `ReferenceAssetParityTest`.

## Parser evidence used by the comparisons

Focused instruction dumps from the supplied APK establish the following behavior for this revision:

- `.txt` layouts use `SimpleKeyboardParser`; `.json` layouts use `JsonKeyboardParser`.
- Non-alphabet popup sources are ordered `number`, `layout`, `symbols`, `language`, `language_priority`. The default alphabet order is `language_priority`, `number`, `symbols`, `layout`, `language`. Sources accumulate into a set; a key-specific layout popup is not discarded merely because a locale entry exists.
- `$$$` resolves to the locale currency and all of its popups. `$$$1` through `$$$4` resolve to the corresponding popup slot without additional popups. Other slot values remain literal labels.
- Element IDs 5 and 6 are the main and shifted symbol pages; both use an ellipsis period popup. Alphabet pages use locale punctuation.
- For a locale with `[number_row]`, changing the localized-row setting prepends the previous row's digit to that digit's popup list before the fraction/symbol defaults.

These notes describe the supplied APK, not a newer upstream HeliBoard revision. The fixtures remain the authority for the exact characters compared here.

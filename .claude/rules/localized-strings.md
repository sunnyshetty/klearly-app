---
paths:
  - "app/src/main/**"
---

# Localized strings

Every string a user can see or hear (including screen-reader text) goes in
`app/src/main/res/values/strings.xml`. Kotlin and XML code only reference it.

**Applies to:** Compose `Text`, labels, placeholders, buttons, snackbars, dialogs,
error messages, `contentDescription`, the manifest `android:label`, and any
message a ViewModel or repository surfaces to the UI.

**How to add one:**
1. Add the entry to `strings.xml`. Group entries by screen, with an XML comment
   heading each group.
2. Reference it instead of writing a literal:
   - Composable: `stringResource(R.string.product_list_title)`
   - With arguments: `stringResource(R.string.product_price, price)`
   - Counts: `pluralStringResource(R.plurals.products_count, count, count)`
   - XML (manifest, layouts): `@string/app_name`
   - Where a `Context` is already available (Activity, Application):
     `context.getString(R.string.…)`
3. ViewModels and the data layer never hold a `Context` and never resolve strings.
   They expose a `@StringRes Int` or a `UiText` type, and the composable resolves it.

**Naming:** `snake_case`, as `<screen>_<element>[_<purpose>]`.
- Screen text: `product_list_title`, `product_form_name_error_empty`
- Shared text: `common_retry`, `common_cancel`
- User-facing errors: `error_rate_limited`, `error_network`, `error_item_read_only`
- Content descriptions: `<screen>_<element>_cd`

**Format:**
- Use positional placeholders (`%1$s`, `%2$d`).
- Never build a sentence by concatenating strings or with `"$a $b"` templates. Put
  the whole sentence in one resource.
- Use `<plurals>` for anything that depends on a count.
- Escape `\'`, `\"`, `&amp;` and `&lt;`. Use `…` rather than `...`.
- Add `translatable="false"` to text that must not be translated, such as the brand
  name `Klearly` in `app_name`.

**Not user-visible, so leave inline:** log messages, exception messages that are
never shown to users, `TAG`s, API paths, query and JSON keys (`price`, `Price`),
test tags, navigation routes, preference keys, data that comes from the API (a
product's `name`), and sample values in `@Preview` functions and test fixtures.
If a value is both shown to the user and used as a key, keep the key inline and
add a separate display resource.

**Before finishing a change,** search for hardcoded user-visible text and check
every hit:

```bash
grep -rnE '(Text|contentDescription|label|placeholder|title|text|message)\s*[=(]\s*\(?\s*"[^"]*[A-Za-z][^"]*"' app/src/main/java
grep -rnE 'android:(label|text|hint|contentDescription|title)="[^@]' app/src/main
```

The search is a backstop, not a proof. Also read the diff for strings passed
through variables, like `Snackbar(message = msg)`, and check where they come from.

# GST Invoice Processor - Project Plan

## 1. Product Overview

A simple, multi-tenant billing application for small local shops.

- The **admin** (you) runs one server and manages all shops.
- Each **shop** gets one shopkeeper login (username + password) created by the admin.
- The shopkeeper manages their own **products**, creates **bills** for customers, and stores their bill history.
- **GST is optional per shop**: shops with a GSTIN get GST tax lines on bills; shops without one get plain bills.
- Every shop's data is fully isolated from every other shop.
- The admin can **disable** a shop (for example, when payment is not received). A disabled shop cannot log in, but its data is kept and can be re-enabled.

## 2. Roles

| Role | Who | Can do |
|------|-----|--------|
| ADMIN | You (one or more admin accounts) | Create shops, create shop accounts, enable/disable shops, reset shop passwords, view all shops' usage, view and download old bills |
| SHOP | One shopkeeper per shop | Log in, manage own products, create bills, view/download own bills, view own GST summary and CSV export |

## 3. Decisions (confirmed)

1. **GST-free bills:** when the shop has no GSTIN, the bill shows no tax lines and is labelled **"Bill of Supply"**.
2. **One login per shop:** each shop has exactly one shopkeeper account.
3. **Suspension:** disabling a shop blocks login only. No data is deleted. Re-enabling restores access.
4. **Scan / AI invoice reading:** removed completely (controllers, services, purchases, scan UI, `AI_*` settings, `AI_API_KEY`).
5. **Bill numbering:** automatic, per shop, per financial year, format `PREFIX/FY/0001`.
6. **Reports:** monthly GST summary and CSV export are kept.
7. **Deployment:** runs on the admin's own PC for now. No HTTPS or public domain yet.
8. **After disable:** a disabled shop cannot log in. The admin can still view and download that shop's old bills from the admin side.

## 4. Authentication Model

- **Replaces** the current token-link system (`#token=` URLs and `X-Shop-Token` header). Tokens are removed entirely.
- **Single login page** for both roles (`/admin-login.html`). The user's role decides the landing page:
  - ADMIN -> `/admin.html`
  - SHOP -> `/app.html`
- Passwords are stored as **BCrypt hashes** only. Plain passwords are never stored.
- Sessions use Spring Security's session cookie (form login). CSRF protection stays on for form posts.
- A disabled shop's account is rejected at login, and any active session is invalidated on the next request.
- Logout works for both roles.

## 5. Data Model

### users
| Column | Type | Notes |
|--------|------|-------|
| id | bigint PK | |
| username | varchar, unique | login name |
| password_hash | varchar | BCrypt, prefixed `{bcrypt}` |
| name | varchar | display name |
| mobile | varchar | optional |
| role | varchar | `ADMIN` or `SHOP` |
| shop_id | bigint FK -> shops, nullable | set for SHOP accounts, null for ADMIN |
| active | boolean | false blocks login |

### shops
Existing table. Used fields: `code` (unique short ID), `name`, `config` (JSON), `active`.
- `config.gstin` optional. When empty, the shop is a GST-free shop.
- `config.stateCode`, `config.address`, `config.phone`, `config.invoicePrefix`, `config.financialYearStart`, `config.defaultGstRate`, `config.billFields`, `config.productFields`.

### products
Existing table: name, description, price, hsn_code, unit, gst_rate, custom_fields (JSON), active, shop_id.

### invoices (bills)
Existing table: invoice_number, invoice_date, due_date, customer name/GSTIN/address/state, totals, type (`SALE`), status (`CONFIRMED`), source (`MANUAL`), shop_id, custom_fields.
- Purchase-related fields (`scan_raw`, `scan_file_path`, `scan_mime`, `validation`) are no longer used after scan removal.

### invoice_items, invoice_seq
Existing, unchanged.

### Removed tables/entities
- `access_tokens` (AccessToken) - removed.
- `scan_usage` (ScanUsage) - removed.
- Purchase invoices (`type = PURCHASE`, `source = SCAN`) - removed from the UI and reports.

## 6. Configuration

### Environment variables (final)
| Variable | Required | Purpose |
|----------|----------|---------|
| DB_URL | yes | PostgreSQL JDBC URL |
| DB_USER | yes | DB user |
| DB_PASSWORD | yes | DB password |
| APP_ADMIN_USERNAME | yes | first admin username, created on first start |
| APP_ADMIN_PASSWORD | yes (first run) | first admin password, BCrypt-hashed on creation, never stored in plain text |
| APP_SEED | no | load sample shops on startup |

### Removed variables
- `APP_ADMIN_PASSWORD_HASH` - replaced by `APP_ADMIN_PASSWORD`.
- `AI_API_KEY`, `AI_BASE_URL`, `AI_MODEL` - removed with scan.

## 7. Features by Screen

### Admin screens (`/admin.html`)
- **Shops list:** code, name, active status, bills created, last activity.
- **Create shop:** shop code, shop name, shop details (address, phone, optional GSTIN, state code, invoice prefix, FY start, default GST rate), and the shopkeeper's username + password.
- **Edit shop:** update shop details.
- **Enable / disable shop:** toggle; a disabled shop's login is blocked.
- **Reset shopkeeper password:** set a new password for a shop's account.
- **View shop bills:** read-only list and PDF download for any shop, including disabled ones.

### Shopkeeper screens (`/app.html`)
- **Products:** list, add, edit, delete (own shop only).
- **New bill:** customer name, optional customer GSTIN, address, state, invoice date, line items (product pick or free text), quantity, rate, discount, GST % per line.
  - If the shop has a GSTIN: CGST+SGST (same state) or IGST (different state) are calculated and shown.
  - If the shop has no GSTIN: no tax lines; bill is labelled "Bill of Supply".
- **Bills list:** filter by date and search (customer or invoice number), view, download PDF.
- **Reports:** monthly GST summary (only meaningful for GST shops) and CSV export by date range.
- **Logout.**

## 8. API (after the change)

Authentication: session cookie from form login. All `/api/**` require SHOP role; `/admin-api/**` require ADMIN role.

### Admin API (`/admin-api`)
| Method | Path | Purpose |
|--------|------|---------|
| GET | /shops | list shops |
| POST | /shops | create shop + shopkeeper account |
| PUT | /shops/{id} | update shop details |
| PUT | /shops/{id}/active | enable or disable shop |
| PUT | /shops/{id}/password | reset shopkeeper password |
| GET | /shops/usage | usage stats per shop |
| GET | /shops/{id}/bills | list a shop's bills (read-only) |
| GET | /bills/{id}/pdf | download any bill PDF (admin) |

### Shop API (`/api`)
| Method | Path | Purpose |
|--------|------|---------|
| GET | /config | own shop config |
| GET/POST/PUT/DELETE | /products | own product master |
| POST | /bills | create bill |
| GET | /bills | list own bills (filters) |
| GET | /bills/{id} | view own bill |
| GET | /bills/{id}/pdf | download own bill PDF |
| GET | /reports/gst-summary | monthly summary (GST shops) |
| GET | /reports/export | CSV export |

### Removed endpoints
- All `/admin-api/shops/{id}/tokens` and `/admin-api/tokens/{id}`.
- All `/api/scan`, `/api/purchases`, `/api/scan/remaining`.
- `X-Shop-Token` header support.

## 9. Security Rules

- Every query on shop data is filtered by the logged-in user's `shop_id`. A shopkeeper can never read another shop's data.
- Admin-only endpoints reject SHOP users (role check).
- Disabled shops are rejected at login and on each request while the session is active.
- Passwords: BCrypt only. Admin password reset sets a new hash; old password stops working.
- CSRF protection stays enabled for form posts.
- No secrets in code or in committed files. `.env` stays out of version control.
- Error responses do not expose stack traces (`server.error.include-stacktrace=never`).

## 10. Build Steps

Each step is compiled (`mvn -q compile`) and checked before the next one starts.
Status key: **[DONE]**, **[PENDING]**.

### Progress

| Step | Title | Status |
|------|-------|--------|
| 1 | Users and roles (shop link on users) | DONE |
| 2 | Role-aware login and disabled-shop block | DONE |
| 3 | Admin creates shop + shopkeeper account | DONE |
| 4 | Enable/disable shop and reset password | DONE |
| 5 | Shop API uses session instead of token | DONE |
| 6 | Remove tokens | DONE |
| 7 | Update shop UI (login, logout, no token links) | DONE |
| 8 | Remove scan feature | DONE |
| 9 | Remove purchases from reports | DONE |
| 10 | Update config files and docs | DONE |
| 11 | End-to-end test | PENDING |

### Step 1 - Users and roles [DONE]
- Added optional `shop` reference to `AppUser` (`users.shop_id`, nullable).
- ADMIN accounts leave `shop_id` null; SHOP accounts point to their shop.
- `role` already accepts any string, so `SHOP` needs no schema change.
- Files: `Models.java`.

### Step 2 - Role-aware login and disabled-shop block [DONE]
- `userDetailsService`: a SHOP account whose shop is inactive (or missing) throws `DisabledException`, so login fails.
- Form login uses a success handler: ADMIN -> `/admin.html`, SHOP -> `/app.html`.
- Token filter kept for now (removed in Step 6).
- Files: `Security.java`.

### Step 3 - Admin creates shop + shopkeeper account [DONE]
- `POST /admin-api/shops` takes shop fields plus `username` and `password`.
- In one transaction: saves the shop, then creates a SHOP user linked to it with a BCrypt password.
- Validation: shop code and name required; GSTIN optional (blank = GST-free shop); username required and unique; password at least 6 characters. Any failure rolls back.
- Files: `AdminController.java` (rewritten), `Repos.java`.

### Step 4 - Enable/disable shop and reset password [DONE]
- `PUT /admin-api/shops/{id}/active` with `{"active": true|false}`. Disabling blocks the shopkeeper's login (Step 2 check). Data is kept.
- `PUT /admin-api/shops/{id}/password` with `{"password": "..."}`. Resets the shopkeeper's BCrypt hash; minimum 6 characters.
- Added `UserRepository.findByShop(Shop)`.
- Files: `AdminController.java`, `Repos.java`.

### Step 5 - Shop API uses session instead of token [DONE]
- Change `ShopController`, `BillController`, `ReportController` to get the shop from the logged-in SHOP user (`Authentication` -> `AppUser` -> `Shop`) instead of `Security.ShopContext` set by the token filter.
- Remove the `X-Shop-Token` requirement from these controllers.
- Every query is filtered by that shop (tenant isolation).
- Files: `ShopController.java`, `BillController.java`, `ReportController.java`, `Security.java` (helper to resolve current shop).
- Compile.

### Step 6 - Remove tokens [DONE]
- Delete `TokenFilter` and its bean/registration in `Security.java`.
- Delete `TokenUtil`, `AccessToken` entity, `AccessTokenRepository`.
- Remove token generation from `DataSeeder` and its `demo-links.txt` output.
- Remove any remaining `X-Shop-Token` usage.
- Files: `Security.java`, `Models.java`, `Repos.java`, `DataSeeder.java`.
- Compile.

### Step 7 - Update shop UI [DONE]
- `app.js`: remove `#token=` handling and `localStorage` token; send requests with the session (same-origin cookie); on 401 redirect to `/admin-login.html`.
- `app.html`: remove token instructions block; add a Logout button (POST `/admin-logout`).
- Show "Logged in as <shop name>" from `/api/config`.
- Test in browser: shopkeeper login lands on `/app.html`, products and bills load.
- Files: `app.js`, `app.html`.

### Step 8 - Remove scan feature [DONE]
- Delete `ScanController.java`, `ScanService.java`, `ScanLimitExceededException.java`.
- Remove purchase endpoints and scan UI from `app.js` / `app.html`.
- Remove `ScanUsage` entity and `ScanUsageRepository`, and `scan_usage` usage.
- Remove `AI_API_KEY`, `AI_BASE_URL`, `AI_MODEL` from `application.properties`, `.env`, `.env.example`, `docker-compose.yml`.
- Remove scan fields from `Invoice` only if no code reads them (see step 9).
- Compile.

### Step 9 - Remove purchases from reports [DONE]
- `ReportController`: GST summary and CSV export use only `type = SALE`.
- Remove purchase totals and the purchases block from the summary response and UI.
- Compile.

### Step 10 - Update config files and docs [DONE]
- `application.properties`: confirm `app.admin.username` / `app.admin.password` only; no token or AI settings.
- `docker-compose.yml`: remove `AI_*`; keep `DB_*` and `APP_ADMIN_*`.
- `.env.example`: final variable list (section 6).
- `README.md`: update quick start for the new login model.
- Confirm `.gitignore` lists `.env` and `target/`.

### Step 11 - End-to-end test [PENDING]
1. Admin creates shop A with a valid GSTIN and shop B without GSTIN.
2. Shopkeeper A logs in, creates a bill: CGST/SGST or IGST lines shown.
3. Shopkeeper B logs in, creates a bill: no tax lines, labelled "Bill of Supply".
4. Shopkeeper A cannot see shop B's bills or products.
5. Admin disables shop B; its login fails; an open session is rejected.
6. Admin re-enables shop B; login works; old bills intact.
7. Admin resets shop B's password; old fails, new works.
8. PDF download works for shopkeeper (own bill) and admin (any bill).
9. Monthly GST summary and CSV export work.
10. No token or scan features remain.

### Progress log
- Steps 1 to 10 completed and compiled.
- Admin Create Shop form now includes Shopkeeper Username and Password fields.
- Fixed admin page blank screen (form was nested inside the hidden list container; extra closing tag removed).
- Removed unused files: `src/test/`, `target/`, `__pycache__/`, `PLACEHOLDERS.md`, `STATUS.md`, `STRUCTURE.txt`, `demo-links.txt`, `run-local.ps1`.
- Next: Step 11 (End-to-end test).

## 11. Testing Checklist

- [ ] Admin login works and lands on the admin page.
- [ ] Shopkeeper login works and lands on the shop page.
- [ ] Wrong password is rejected.
- [ ] Admin creates a shop with GSTIN; bill shows CGST/SGST or IGST.
- [ ] Admin creates a shop without GSTIN; bill shows no tax and "Bill of Supply".
- [ ] Shopkeeper A cannot see Shopkeeper B's bills or products (try by changing IDs in the URL).
- [ ] Admin disables a shop; its login fails; an open session is rejected on next request.
- [ ] Admin re-enables a shop; login works again; old bills are intact.
- [ ] Admin resets a password; old password fails, new password works.
- [ ] PDF downloads for own bills (shopkeeper) and any bill (admin).
- [ ] Monthly GST summary and CSV export work.
- [ ] No token links or scan features remain in the UI.
- [ ] App starts with only the env variables from section 6.

## 12. Out of Scope (for now)

- Scan / AI invoice reading.
- Multiple staff logins per shop.
- Payment collection or billing of shops inside the app.
- HTTPS, public domain, and hosting.
- Email or SMS notifications.
- Mobile-specific UI.
- Deleting shops or hard-deleting bills.

## 13. Open Items

- None currently. Add questions here as they come up during the build.

# OndaPlayer website

Static EN/RU site for the OndaPlayer app, in the dark cyan LudensScope style.
No build step, no dependencies.

```
index.html          English page
ru/index.html       Russian page
styles.css          shared design (LudensScope palette: #01141b, #7beeff, #ffc46b)
app.js              header, mobile menu, reveal, manifest-driven download links, snow
assets/             icon, phone screenshots, themes/ (7 player shots), OG images
404.html            not-found page
_headers            Cloudflare headers
_redirects          /en/* → /
robots.txt, sitemap.xml
wrangler.jsonc      Worker name + static-assets config
.assetsignore       dev files kept out of the deployed assets
tools/              screenshot / CDP eval helpers (dev only)
```

## Canonical URLs

The site is live at **https://ondaplayer.pages.dev/** (and `/ru/`) as the Cloudflare
Pages project `ondaplayer`, built from this `site/` directory by the Pages Git
integration. `ondaplayer.com` is taken by an unrelated streaming site.

If the project name or domain changes, update:

- `canonical`, `og:url`, `og:image`, `twitter:image` and the `hreflang` links in
  both `index.html` and `ru/index.html`
- `robots.txt` and `sitemap.xml`
- the OG image files only if the domain is ever added to them (they are currently
  domain-free)

## Download links

The hero buttons and both download cards carry static GitHub asset URLs for
fallback. On load, `app.js` fetches
`https://raw.githubusercontent.com/ltillegal/pulse-builds/main/latest.json` and
updates the version labels and links from `versionName` / `apkUrl` and
`ios.versionName` / `ios.ipaUrl`. If the fetch fails the static links still work.

When releases change, the fallback URLs in both HTML files should be refreshed
(e.g. on the next major release). The manifest itself is the source of truth.

## Screenshots

The phone images are Android screenshots of OndaPlayer 1.9.47 (English UI),
except `equalizer.jpg`, which is still from 1.9.42 because the test phone is
currently on the Android Free tier. Screenshots are cropped to remove the
status bar and system navigation bar, then resized to 720 px wide:

- `player.jpg` — now playing with the spectrum wave and tape-deck controls (also used in the OG cards)
- `library.jpg` — library: genres, years and smart lists
- `songs.jpg` — songs list with search and A–Z index
- `equalizer.jpg` — equalizer enabled with the Jazz preset selected (1.9.42; Android Full)
- `themes/*.jpg` — the player in all seven themes (Blue, Dark, Light, Magenta,
  Green, Red, Orange), used by the interactive theme picker; see below

The seven `themes/*.jpg` shots are from 1.9.47; the app's palette is applied
to the player, buttons and Genre curve. The status bar above the phone is
synthetic and its colours are switched together with the screenshot by
`app.js`.

Regenerate them by taking fresh `adb exec-out screencap -p` screenshots and running
the crop (top 64 px, bottom 100 px) with ImageMagick. Assets are cached for a
day, so bump the `?v=` query on replaced screenshots and on `app.js` when it
changes.

## Deploy on Cloudflare

The site is deployed as a Cloudflare **Pages** project (`ondaplayer`) connected to
this repository; the same static files also work as a Worker with assets. From
this directory:

```bash
npx wrangler login
npx wrangler deploy --temporary      # no account needed: returns a 60-minute preview + claim URL
# or, after login / after claiming the temporary account:
npx wrangler deploy
```

`wrangler.jsonc` in this folder configures the Worker name (`ondaplayer`) and
`assets.directory = "."`. A temporary deploy is live for 60 minutes; the claim
link turns it into a permanent account and deployment. During that window the
same directory can be redeployed and the claim/live URLs stay the same.

For a Cloudflare Pages project instead, connect the repository in the dashboard
(**Workers & Pages → Create → Pages → Connect to Git**, framework preset *None*,
build command empty, output directory `site`) or use
`npx wrangler pages deploy . --project-name=ondaplayer`.

The Cloudflare project name `ondaplayer` gives `https://ondaplayer.pages.dev` on
Pages; the temporary Worker deployment gets a `*.workers.dev` URL. A custom
domain can be attached after the account is claimed. Canonical URLs in the HTML
files must be updated when the domain changes.

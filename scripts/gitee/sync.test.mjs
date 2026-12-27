import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
import {test} from 'node:test';
import {domesticManifest, publishDomesticManifest} from './manifest.mjs';
import {planRelease, syncRelease} from './sync-release.mjs';

const tag = 'v2.0.1', apk = `LazyScroll-${tag}.apk`;
const gh = n => `https://github.com/xmx-emm/LazyScroll/releases/download/${tag}/${n}`;
const gt = n => `https://gitee.com/mengxin_code/LazyScroll/releases/download/${tag}/${n}`;
const source = {versionCode: 5, versionName: '2.0.1', url: gh(apk), notes: 'n'};
const verified = (m = source) => new Map([[apk, {url: gt(apk)}], ['latest.json', {url: gt('latest.json'), text: JSON.stringify(m)}]]);
const b64 = v => Buffer.from(JSON.stringify(v)).toString('base64');

test('manifest only swaps the download url', () => {
  assert.deepEqual(domesticManifest(tag, verified()), {...source, url: gt(apk)});
  assert.equal(domesticManifest(tag, new Map([[apk, {url: gt(apk)}]])), null);
});
test('mismatched manifests are rejected', () => {
  for (const bad of [{versionName: '2.0.2'}, {versionCode: 0}, {url: 'https://example.com/a.apk'}]) {
    assert.throws(() => domesticManifest(tag, verified({...source, ...bad})));
  }
});
test('backfilling an old release never downgrades the feed', async () => {
  const calls = [];
  const request = async (url, o = {}) => { calls.push(o.method || 'GET'); return {sha: 's', content: b64({...source, versionCode: 9})}; };
  assert.equal(await publishDomesticManifest(tag, verified(), request), false);
  assert.deepEqual(calls, ['GET']);
});
test('two and three part stable tags are accepted, prereleases are not', () => {
  const release = t => ({tag_name: t, draft: false, prerelease: false});
  const asset = t => [{name: 'a.apk', size: 1, state: 'uploaded', browser_download_url: `https://github.com/xmx-emm/LazyScroll/releases/download/${t}/a.apk`}];
  for (const t of ['v2.0', 'v2.0.1']) assert.equal(planRelease(release(t), asset(t)).mirrored.length, 1);
  for (const t of ['v2', 'v2.0-beta', '2.0.1']) assert.throws(() => planRelease(release(t), asset(t)));
});
test('full sync into an empty Gitee repository publishes the feed last', async () => {
  const files = {[apk]: Buffer.from('apk-bytes'), 'latest.json': Buffer.from(JSON.stringify(source))};
  const assets = Object.entries(files).map(([name, b], i) => ({id: i + 1, name, size: b.length, state: 'uploaded', browser_download_url: gh(name), digest: `sha256:${createHash('sha256').update(b).digest('hex')}`}));
  const steps = []; let feed;
  const request = async (url, {method = 'GET', body} = {}) => {
    if (url.startsWith('https://api.github.com')) return url.includes('/assets') ? assets : {id: 7, tag_name: tag, name: tag, body: 'notes'};
    if (url.endsWith('/raw/updates/latest.json')) return feed;
    if (/releases\/download/.test(url)) return files[url.split('/').pop()];
    if (url.includes('/contents/') && method === 'POST') { feed = Buffer.from(body.content, 'base64'); steps.push('feed'); return {}; }
    if (url.includes('/contents/')) return [];
    if (url.includes('/branches')) { steps.push(`branch ${method}`); return method === 'GET' ? null : {}; }
    if (url.includes('/attach_files')) { if (method === 'GET') return []; const n = body.get('file').name; steps.push(n); return {id: 1, name: n, browser_download_url: gt(n)}; }
    if (url.includes('/releases/tags/')) return null;
    return {id: 3, tag_name: tag};
  };
  await syncRelease({tag, giteeToken: 'x', request, pushTag: async () => steps.push('push'), log() {}});
  assert.deepEqual(steps, ['push', apk, 'latest.json', 'branch GET', 'branch POST', 'feed']);
  assert.equal(JSON.parse(feed).url, gt(apk));
});

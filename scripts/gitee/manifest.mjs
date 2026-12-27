import {Buffer} from 'node:buffer';

const API = 'https://gitee.com/api/v5/repos/mengxin_code/LazyScroll';
const RAW = 'https://gitee.com/mengxin_code/LazyScroll/raw/updates/latest.json';
export const apkName = tag => `LazyScroll-${tag}.apk`;

/** 核对 GitHub 清单与已校验的 APK，返回只替换下载地址的 Gitee 清单；没有清单的旧版本返回 null。 */
export function domesticManifest(tag, verified) {
  const source = verified.get('latest.json');
  if (!source) return null;
  const manifest = JSON.parse(source.text);
  const name = apkName(tag), artifact = verified.get(name);
  if (`v${manifest.versionName}` !== tag || !Number.isSafeInteger(manifest.versionCode) || manifest.versionCode <= 0
    || manifest.url !== `https://github.com/xmx-emm/LazyScroll/releases/download/${tag}/${name}`
    || artifact?.url !== `https://gitee.com/mengxin_code/LazyScroll/releases/download/${tag}/${name}`) {
    throw new Error('latest.json does not match the release tag and verified APK');
  }
  return {...manifest, url: artifact.url};
}

async function verifyPublished(request, manifest) {
  const published = await request(RAW, {binary: true, maxBytes: 65536});
  if (JSON.stringify(JSON.parse(Buffer.from(published).toString('utf8'))) !== JSON.stringify(manifest)) {
    throw new Error('Public Gitee update feed has not returned the committed manifest; rerun to verify');
  }
}

export async function publishDomesticManifest(tag, verified, request) {
  const manifest = domesticManifest(tag, verified);
  if (!manifest) return false;
  const response = await request(`${API}/contents/latest.json?ref=updates`, {allow404: true});
  // Gitee 对不存在的分支或文件返回 HTTP 200 加空数组
  const current = Array.isArray(response) && response.length === 0 ? null : response;
  if (current) {
    if (typeof current.content !== 'string' || typeof current.sha !== 'string') throw new Error('Unexpected Gitee updater file response');
    const old = JSON.parse(Buffer.from(current.content, 'base64').toString('utf8'));
    if (manifest.versionCode < old.versionCode) return false; // 补同步旧版本不能让更新源降级
    if (manifest.versionCode === old.versionCode) {
      if (JSON.stringify(old) !== JSON.stringify(manifest)) throw new Error('Conflicting manifest for an already published version');
      await verifyPublished(request, manifest);
      return false;
    }
  } else if (!await request(`${API}/branches/updates`, {allow404: true})) {
    await request(`${API}/branches`, {method: 'POST', body: {branch_name: 'updates', refs: tag}});
  }
  await request(`${API}/contents/latest.json`, {method: current ? 'PUT' : 'POST', body: {
    branch: 'updates', message: `Publish update feed ${tag}`,
    content: Buffer.from(JSON.stringify(manifest, null, 2) + '\n').toString('base64'),
    ...(current ? {sha: current.sha} : {}),
  }});
  await verifyPublished(request, manifest); // 与客户端读取的公开地址一致
  return true;
}

import { describe, expect, it } from 'vitest';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';

const navbar = readFileSync(resolve(__dirname, 'Navbar.vue'), 'utf8');

/**
 * 工单5 N-04：顶栏图标按钮（消息 / 外观 / 全屏）缺读屏名字（accessible name）。
 * 给每个图标按钮补中文 aria-label + title；全屏按钮按当前状态在「全屏 / 退出全屏」间切换；
 * 手机档搜索图标同样补名字，并能用键盘打开。
 */
describe('顶栏图标按钮读屏名字（N-04）', () => {
  it('消息按钮：button 带 aria-label="消息" 与 title="消息"', () => {
    expect(navbar).toMatch(/<button[^>]*:aria-label="t\('navbar\.message'\)"[^>]*:title="t\('navbar\.message'\)"[^>]*>/);
    const tag = navbar.slice(navbar.search(/:?aria-label="(?:t\('navbar\.message'\)|消息)"/) - 140, navbar.search(/:?aria-label="(?:t\('navbar\.message'\)|消息)"/) + 80);
    expect(tag).toContain('<button');
    expect(tag).toContain(`:title="t('navbar.message')"`);
  });

  it('外观按钮：button 带 aria-label="外观" 与 title="外观"', () => {
    expect(navbar).toMatch(/<button[^>]*appearance-entry[^>]*:aria-label="t\('layout\.navbar\.appearance'\)"[^>]*:title="t\('layout\.navbar\.appearance'\)"[^>]*>/);
    expect(navbar).toContain(`:aria-label="t('layout.navbar.appearance')"`);
    expect(navbar).toContain(`:title="t('layout.navbar.appearance')"`);
  });

  it('全屏按钮：aria-label / title 跟随全屏状态（全屏 ↔ 退出全屏），键盘也能触发', () => {
    expect(navbar).toContain('const { isFullscreen, toggle: toggleScreenfull } = useFullscreen();');
    expect(navbar).toContain("const fullscreenLabel = computed(() => (isFullscreen.value ? t('navbar.exitFull') : t('navbar.full')));");
    const fullscreenTag = navbar.slice(navbar.indexOf('<screenfull'), navbar.indexOf('/>', navbar.indexOf('<screenfull')));
    expect(fullscreenTag).toContain(':aria-label="fullscreenLabel"');
    expect(fullscreenTag).toContain(':title="fullscreenLabel"');
    expect(fullscreenTag).toContain('role="button"');
    expect(fullscreenTag).toContain('tabindex="0"');
    expect(fullscreenTag).toContain('@keydown.enter.prevent="toggleScreenfull"');
    expect(fullscreenTag).toContain('@keydown.space.prevent="toggleScreenfull"');
  });

  it('手机档搜索图标也有名字与键盘入口；已有桌面搜索按钮名字保持不变', () => {
    expect(navbar).toContain(`:aria-label="t('layout.navbar.searchPageAria')"`);
    const mobileSearch = navbar.slice(navbar.indexOf("proxy.$t('navbar.search')"), navbar.indexOf("proxy.$t('navbar.search')") + 400);
    expect(mobileSearch).toContain('role="button"');
    expect(mobileSearch).toContain(`:aria-label="t('layout.navbar.searchPageAria')"`);
    expect(mobileSearch).toContain(`:title="t('layout.navbar.searchPageAria')"`);
    expect(mobileSearch).toContain('@keydown.enter.prevent="openPalette"');
  });
});

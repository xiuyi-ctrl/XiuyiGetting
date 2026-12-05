# -*- coding: utf-8 -*-
"""咻咿 · 记录类界面美术稿：批量提取 / 合并提取记录 / 回收站。
复用 pages/extraction 的色板、线性图标与 Noto Sans SC，保持整体蓝色风格。"""
from pathlib import Path
import math

p = Path(__file__).resolve().parent
(p / 'assets').mkdir(parents=True, exist_ok=True)

paths = {
 'link': '<path d="M10,7 L12,5 A4.95,4.95 0,0 1,19 12 L17,14 M14,17 L12,19 A4.95,4.95 0,0 1,5 12 L7,10 M8.5,15.5 L15.5,8.5"/>',
 'open': '<path d="M14 3h7v7m0-7L10 14M10 4H5a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2h13a2 2 0 0 0 2-2v-5"/>',
 'scan': '<path d="M3 8V4a1 1 0 0 1 1-1h4m8 0h4a1 1 0 0 1 1 1v4m0 8v4a1 1 0 0 1-1 1h-4M8 21H4a1 1 0 0 1-1-1v-4M6 12h12"/>',
 'globe': '<circle cx="12" cy="12" r="9"/><ellipse cx="12" cy="12" rx="4" ry="9"/><path d="M3 12h18M5 6.5h14M5 17.5h14"/>',
 'download': '<path d="M12 3v12m-5-5 5 5 5-5M4 15v5a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-5"/>',
 'select': '<path d="M11 4H5a1 1 0 0 0-1 1v14a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-6M10 11l3 3 8-9"/>',
 'history': '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>',
 'chevron': '<path d="m6 9 6 6 6-6"/>',
 'chevron-right': '<path d="m9 6 6 6-6 6"/>',
 'back': '<path d="m15 5-7 7 7 7"/>',
 'up': '<path d="M12 20V4m-6 6 6-6 6 6"/>',
 'pause': '<path d="M8 5v14M16 5v14"/>',
 'play': '<path d="m8 4 12 8-12 8Z"/>',
 'paste': '<rect x="6" y="5" width="14" height="16" rx="2"/><rect x="9" y="2" width="8" height="5" rx="1.5"/>',
 'copy': '<rect x="8" y="8" width="13" height="13" rx="2"/><path d="M16 4V3H3v13h1"/>',
 'check': '<path d="m5 12 4 4L19 6"/>',
 'info': '<circle cx="12" cy="12" r="9"/><path d="M12 11v6M12 7h.01"/>',
 'plus': '<path d="M12 5v14M5 12h14"/>',
 'trash': '<path d="M3 6h18M8 6V4a1 1 0 0 1 1-1h6a1 1 0 0 1 1 1v2m2 0v14a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V6"/><path d="M10 11v6M14 11v6"/>',
 'restore': '<path d="M9 14 4 9l5-5"/><path d="M4 9h10a6 6 0 0 1 0 12h-3"/>',
 'lock': '<rect x="5" y="11" width="14" height="10" rx="2"/><path d="M8 11V7a4 4 0 0 1 8 0v4"/>',
 'search': '<circle cx="11" cy="11" r="7"/><path d="m21 21-4.3-4.3"/>',
 'merge': '<path d="M7 4v5a5 5 0 0 0 5 5 5 5 0 0 0 5-5V4"/><path d="M12 14v6"/><path d="m9 17 3 3 3-3"/>',
 'close': '<path d="M18 6 6 18M6 6l12 12"/>',
 'image': '<rect x="3" y="3" width="18" height="18" rx="2"/><circle cx="9" cy="9" r="2"/><path d="m21 15-3.5-3.5a2 2 0 0 0-3 0L6 20"/>',
 'music': '<path d="M9 18V5l12-2v13"/><circle cx="6" cy="18" r="3"/><circle cx="18" cy="16" r="3"/>',
 'book': '<path d="M4 19.5A2.5 2.5 0 0 1 6.5 17H20"/><path d="M6.5 2H20v20H6.5A2.5 2.5 0 0 1 4 19.5v-15A2.5 2.5 0 0 1 6.5 2z"/>',
 'film': '<rect x="3" y="3" width="18" height="18" rx="2"/><path d="M7 3v18M17 3v18M3 8h4M3 16h4M17 8h4M17 16h4"/>',
 'layers': '<path d="m12 2 9 5-9 5-9-5 9-5"/><path d="m3 12 9 5 9-5M3 17l9 5 9-5"/>',
}
paths['spinner'] = ''.join(
 f'<circle cx="{12+8*math.cos(i*math.pi/4):.3f}" cy="{12+8*math.sin(i*math.pi/4):.3f}" r="1.5" fill="currentColor" stroke="none" opacity="{.18+i*.11:.2f}"/>'
 for i in range(8))
for name, path in paths.items():
 (p / 'assets' / f'{name}.svg').write_text(
  f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">{path}</svg>',
  encoding='utf8')

def ico(name, cls=''):
 return f'<svg class="{cls}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">{paths[name]}</svg>'

def sticker(n):
 rabbit = n % 2 == 0
 ears = '<path d="M34 48V20q0-13 9-13t9 13v25M67 45V20q0-13 9-13t9 13v28" fill="#fff"/><path d="M41 19v21m35-21v21" stroke="#ffa5ba" stroke-width="5"/>' if rabbit else '<path d="m21 48 1-30 23 15m27 0 24-15 1 31" fill="#eeeef5"/>'
 face = f'<ellipse cx="60" cy="69" rx="43" ry="35" fill="{"#fff" if rabbit else "#eeeef5"}"/>'
 eyes = '<path d="m34 63 8-4 8 4m20 0 8-4 8 4"/>' if n % 3 == 0 else '<circle cx="41" cy="63" r="3" fill="#172238"/><circle cx="79" cy="63" r="3" fill="#172238"/>'
 mouth = '<path d="M48 76q12 24 24 0Z" fill="#ffb4c5"/>' if n % 3 != 1 else '<path d="M49 78q11 9 22 0"/>'
 return f'<svg class="sticker" viewBox="0 0 120 120" fill="none" stroke="#172238" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round">{ears}{face}{eyes}{mouth}<ellipse cx="30" cy="76" rx="7" ry="3" fill="#ffc4d3" stroke="none"/><ellipse cx="90" cy="76" rx="7" ry="3" fill="#ffc4d3" stroke="none"/></svg>'

def statusbar():
 return '<div class="statusbar"><b>10:24</b><span>◢ ▰ 100%</span></div>'

def header(title, right=''):
 return f'<header><button class="icon-button">{ico("back")}</button><b>{title}</b>{right}</header>'

def platform_icon(kind):
 # 36dp 圆角方底 + 平台线性图标，统一蓝色调
 glyph = 'music' if kind == 'douyin' else 'book' if kind == 'xhs' else 'film'
 return f'<span class="pf pf-{kind}">{ico(glyph)}</span>'

def badge(text, tone='track'):
 return f'<span class="badge badge-{tone}">{text}</span>'

# ---------- 批量提取 ----------
def batch_row(kind, name, link, state, tone, detail, method, actions, running=False):
 spin = ico('spinner', 'spinner') if running else ''
 act = ''.join(f'<button class="row-act">{a}</button>' for a in actions)
 return f'''<div class="brow"><div class="brow-top">{platform_icon(kind)}<div class="brow-words"><b>{name}</b><span>{link}</span></div>{badge(state, tone)}</div><div class="brow-detail">{spin}{detail}</div><div class="brow-actions"><button class="method">{ico('layers')}{method}</button>{act}</div></div>'''

def batch_phone(dark=False):
 rows = (
  batch_row('xhs', '小红书', 'xhslink.cn/o/7XixSeriBv9', '提取中', 'accent', '正在读取评论素材 · 已找到 12 项', '评论素材', ['暂停'], running=True)
  + batch_row('xhs', '小红书', 'xiaohongshu.com/discovery/item/6a63…', '已完成', 'soft', '已提取 9 项素材 · 主评论 128', '评论素材', ['查看记录'])
  + batch_row('douyin', '抖音', 'v.douyin.com/9QkLm2pXa', '需要处理', 'danger', '未找到评论列表，请打开网页评论区', '作品正文', ['跳过', '移除'])
 )
 summary_card = f'''<button class="merged-card">{ico('history')}<div><b>查看汇总记录</b><span>小红书 · 2 个作品 · 共 17 项素材</span></div>{ico('chevron-right', 'go')}</button>'''
 body = f'''<div class="link-card"><div class="link-input">粘贴多条作品链接或分享文案<br><i>每行一条，自动识别平台</i></div><div class="input-actions"><button class="paste-btn">{ico('paste')}粘贴</button><button class="add-btn">{ico('plus')}加入队列</button></div><label class="merge-check"><span class="box checked">{ico('check')}</span>同平台链接合并为一条记录</label></div><div class="queue-summary">队列 3 条 · 已完成 1 · 待处理 2</div>{rows}{summary_card}'''
 footer = f'''<footer class="batch-footer"><button class="primary grow">{ico('play')}开始提取</button><button class="ghost">清空队列</button></footer>'''
 return f'''<div class="phone {'dark' if dark else ''}">{statusbar()}{header('作品链接')}<main class="batch-main">{body}</main>{footer}<div class="gesture"><i></i></div></div>'''

# ---------- 合并提取记录（底部弹窗） ----------
def merge_row(n, title, meta, checked):
 tick = f'<span class="pick checked">{ico("check")}</span>' if checked else '<span class="pick"></span>'
 return f'''<button class="mrow {'on' if checked else ''}"><span class="mcover">{sticker(n)}</span><div class="mwords"><b>{title}</b><span>{meta}</span></div>{tick}</button>'''

def merge_phone(dark=False):
 # 背景：淡化的记录列表；前景：底部选择弹窗
 behind = ''.join(
  f'<div class="ghost-row"><span class="gc">{sticker(i)}</span><div><b>抖音扫描记录</b><span>评论 · {6+i} 项</span></div></div>'
  for i in range(4))
 rows = (
  merge_row(0, '鸣潮 live 图 · 女儿太美了', '小红书 · 9 项 · 11-29', True)
  + merge_row(2, '鸣潮 live 图 · 原图分享', '小红书 · 8 项 · 11-28', True)
  + merge_row(1, '小红书表情包合集', '小红书 · 12 项 · 11-27', False)
  + merge_row(3, '猫咪动图收藏', '小红书 · 5 项 · 11-26', False)
 )
 sheet = f'''<div class="sheet"><div class="grabber"></div><div class="sheet-head"><div><b>合并提取记录</b><p>选择同一平台的记录，生成汇总记录并去除重复素材。</p></div><button class="sheet-close">{ico('close')}</button></div><div class="search">{ico('search')}<span>搜索要合并的记录</span></div><div class="mlist">{rows}</div><div class="sheet-foot"><span class="sel-count">已选 <b>2</b> 条</span><button class="primary">{ico('merge')}合并选中记录</button></div></div>'''
 return f'''<div class="phone {'dark' if dark else ''}">{statusbar()}{header('提取记录')}<main class="behind">{behind}</main><div class="scrim"></div>{sheet}<div class="gesture"><i></i></div></div>'''

# ---------- 回收站 ----------
def recycle_row(cover, title, detail, days, danger=False):
 dcls = ' class="urgent"' if danger else ''
 return f'''<div class="rrow"><span class="rcover">{cover}</span><div class="rwords"><b>{title}</b><span{dcls}>{detail}</span></div><button class="restore">{ico('restore')}恢复</button></div>'''

def recycle_phone(dark=False, empty=False):
 if empty:
  body = f'''<div class="retention">{ico('info')}<span>删除的记录和收藏保留 7 天。</span></div><div class="empty-bin"><span class="big-icon">{ico('trash')}</span><b>回收站为空</b><p>最近没有可恢复的记录或收藏。</p></div>'''
  return f'''<div class="phone {'dark' if dark else ''}">{statusbar()}{header('回收站')}<main>{body}</main><div class="gesture"><i></i></div></div>'''
 records = (
  recycle_row(f'<span class="thumb">{sticker(0)}</span>', '鸣潮 live 图 · 女儿太美了', '小红书 · 剩余 5 天 · 点击预览', 5)
  + recycle_row(f'<span class="thumb">{sticker(2)}</span>', '抖音表情包 · 搞笑合集', '抖音 · 剩余 1 天 · 点击预览', 1, danger=True)
 )
 favorites = (
  recycle_row(f'<span class="sec-icon">{ico("lock")}</span>', '私密收藏 · 3 项素材', '收藏素材 · 剩余 6 天', 6)
  + recycle_row(f'<span class="sec-icon">{ico("image")}</span>', '未分组收藏 · 12 项', '收藏素材 · 剩余 4 天', 4)
 )
 body = f'''<div class="retention">{ico('info')}<span>删除的记录和收藏保留 7 天，到期自动清除。</span></div><div class="section-title">提取记录</div><div class="section-card">{records}</div><div class="section-title">收藏素材</div><div class="section-card">{favorites}</div><button class="clear-bin">{ico('trash')}清空回收站</button>'''
 return f'''<div class="phone {'dark' if dark else ''}">{statusbar()}{header('回收站')}<main>{body}</main><div class="gesture"><i></i></div></div>'''

css = ''':root{--bg:#f4f6fa;--surface:#fff;--ink:#0f172a;--muted:#536176;--faint:#738198;--line:#dce2ed;--blue:#456bff;--soft:#e7edff;--track:#e9edf4;--danger:#ad4741;--danger-soft:#fbeae9}
@font-face{font-family:Noto;src:url('../home/assets/NotoSansSC.ttf');font-weight:100 900}
*{box-sizing:border-box}body{margin:0;background:#e9edf5;color:#0f172a;font-family:Noto,sans-serif}
button{font:inherit;cursor:pointer;display:flex;align-items:center;justify-content:center;gap:7px;border:0;background:none;color:inherit;padding:0;transition:transform 120ms ease,background 160ms ease}
button:active{transform:scale(.96)}svg{width:20px;height:20px;flex-shrink:0}
.board{padding:28px 32px;width:1282px}.board>h1{font-size:25px;font-weight:800;margin:0 0 5px}.sub{font-size:12px;color:#68758c;margin-bottom:22px}
.row-label{font-size:13px;font-weight:700;color:#456bff;margin:6px 0 12px}
.phones{display:flex;gap:24px;margin-bottom:30px}.phone-wrap>h3{font-size:13px;color:#536176;margin:0 0 10px;font-weight:600}
.phone{--bg:#f4f6fa;--surface:#fff;--ink:#0f172a;--muted:#536176;--faint:#738198;--line:#dce2ed;--blue:#456bff;--soft:#e7edff;--track:#e9edf4;--danger:#ad4741;--danger-soft:#fbeae9;width:390px;height:844px;background:var(--bg);color:var(--ink);position:relative;overflow:hidden;border-radius:22px;box-shadow:0 8px 26px #1c2b4a0d;font-size:13px}
.phone.dark{--bg:#0d1320;--surface:#1a2436;--ink:#f3f6ff;--muted:#bec9dc;--faint:#95a6c1;--line:#303e55;--blue:#708cff;--soft:#24345c;--track:#222e42;--danger:#f09791;--danger-soft:#3a2422}
.statusbar{height:32px;display:flex;justify-content:space-between;padding:8px 19px 0;font-size:12px}.statusbar span{font-size:10px}
header{height:54px;display:flex;align-items:center;padding:0 16px;position:relative;justify-content:space-between}
header>b{font-size:18px;font-weight:750;position:absolute;left:50%;transform:translateX(-50%);pointer-events:none}
.icon-button{width:40px;height:44px;color:var(--ink)}
main{padding:10px 16px 90px;height:758px;overflow:auto;scrollbar-width:none}
.gesture{height:24px;position:absolute;bottom:0;left:0;right:0;background:var(--surface);display:grid;place-items:center}.gesture i{width:112px;height:4px;border-radius:4px;background:var(--ink);opacity:.75}
.primary{background:var(--blue);color:#fff;height:46px;border-radius:12px;font-size:14px;font-weight:700;padding:0 18px}.primary svg{width:18px;height:18px}
.ghost{height:46px;border-radius:12px;font-size:13px;font-weight:650;color:var(--muted);border:1px solid var(--line);background:var(--surface);padding:0 16px}
/* 批量提取 */
.batch-main{padding-bottom:96px}
.link-card{background:var(--surface);border:1px solid var(--line);border-radius:15px;padding:12px;margin-bottom:14px}
.link-input{background:var(--track);border-radius:12px;padding:11px 12px;font-size:13px;line-height:20px;color:var(--faint);min-height:64px}.link-input i{font-style:normal;font-size:11px;color:var(--faint);opacity:.8}
.input-actions{display:flex;gap:9px;margin:11px 0 4px}.paste-btn{width:84px;height:42px;border-radius:11px;border:1px solid var(--line);background:var(--surface);color:var(--muted);font-size:13px;font-weight:650}.paste-btn svg{width:17px;height:17px}
.add-btn{flex:1;height:42px;border-radius:11px;background:var(--soft);color:var(--blue);font-size:13px;font-weight:700}.add-btn svg{width:18px;height:18px}
.merge-check{display:flex;align-items:center;gap:8px;font-size:12px;color:var(--muted);margin-top:11px;font-weight:500}
.box{width:19px;height:19px;border-radius:6px;border:1.5px solid var(--line);display:grid;place-items:center;background:var(--surface)}.box svg{width:13px;height:13px;color:#fff;opacity:0}.box.checked{background:var(--blue);border-color:var(--blue)}.box.checked svg{opacity:1}
.queue-summary{font-size:13px;font-weight:650;color:var(--muted);margin:0 2px 11px}
.brow{background:var(--surface);border:1px solid var(--line);border-radius:14px;padding:12px;margin-bottom:10px}
.brow-top{display:flex;align-items:center;gap:10px}
.pf{width:36px;height:36px;border-radius:9px;display:grid;place-items:center;background:var(--soft);color:var(--blue)}.pf svg{width:19px;height:19px}
.brow-words{flex:1;min-width:0}.brow-words b{font-size:14px;font-weight:750;display:block}.brow-words span{font-size:12px;color:var(--muted);display:block;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;margin-top:1px}
.badge{height:24px;padding:0 9px;border-radius:12px;font-size:11px;font-weight:650;display:inline-flex;align-items:center;flex-shrink:0}
.badge-track{background:var(--track);color:var(--muted)}.badge-soft{background:var(--soft);color:var(--blue)}.badge-accent{background:var(--blue);color:#fff}.badge-danger{background:var(--danger-soft);color:var(--danger)}
.brow-detail{display:flex;align-items:center;gap:6px;font-size:12px;color:var(--muted);margin:9px 0 0 46px;line-height:17px}.brow-detail .spinner{width:15px;height:15px;color:var(--blue);animation:spin 1s linear infinite}
.brow-actions{display:flex;align-items:center;gap:8px;margin:10px 0 0 46px}
.method{height:28px;padding:0 10px;border-radius:12px;background:var(--soft);color:var(--blue);font-size:11px;font-weight:650}.method svg{width:14px;height:14px}
.row-act{height:28px;padding:0 10px;border-radius:12px;font-size:11px;font-weight:600;color:var(--muted);border:1px solid var(--line)}
.merged-card{width:100%;display:flex;align-items:center;gap:11px;background:var(--soft);border-radius:14px;padding:13px 14px;margin-top:2px;text-align:left}.merged-card>svg{width:22px;height:22px;color:var(--blue)}.merged-card div{flex:1}.merged-card b{font-size:13px;font-weight:750;color:var(--ink);display:block}.merged-card span{font-size:11px;color:var(--muted);display:block;margin-top:2px}.merged-card .go{width:18px;height:18px;color:var(--blue)}
.batch-footer{position:absolute;bottom:24px;left:0;right:0;height:72px;display:flex;align-items:center;gap:10px;padding:0 16px;border-top:1px solid var(--line);background:var(--surface)}.batch-footer .grow{flex:1}
/* 合并弹窗 */
.behind{opacity:.4;filter:saturate(.7)}
.ghost-row{display:flex;align-items:center;gap:11px;background:var(--surface);border:1px solid var(--line);border-radius:14px;padding:12px;margin-bottom:10px}.gc{width:44px;height:44px;border-radius:10px;background:var(--track);display:grid;place-items:center;overflow:hidden}.gc .sticker{width:80%;height:80%}.ghost-row b{font-size:13px;font-weight:700;display:block}.ghost-row span{font-size:11px;color:var(--muted)}
.scrim{position:absolute;inset:0;background:#0f172a;opacity:.42}
.phone.dark .scrim{background:#000;opacity:.55}
.sheet{position:absolute;left:0;right:0;bottom:0;background:var(--surface);border-radius:22px 22px 0 0;padding:8px 18px 30px;box-shadow:0 -8px 30px #14254726;max-height:660px;display:flex;flex-direction:column}
.grabber{width:40px;height:4px;border-radius:4px;background:var(--line);margin:4px auto 12px}
.sheet-head{display:flex;align-items:flex-start;gap:10px;margin-bottom:14px}.sheet-head div{flex:1}.sheet-head b{font-size:18px;font-weight:750;display:block}.sheet-head p{font-size:12px;color:var(--muted);line-height:18px;margin:5px 0 0}.sheet-close{width:32px;height:32px;border-radius:9px;background:var(--track);color:var(--muted)}.sheet-close svg{width:17px;height:17px}
.search{display:flex;align-items:center;gap:9px;height:44px;border-radius:12px;background:var(--track);padding:0 13px;color:var(--faint);font-size:13px;margin-bottom:13px}.search svg{width:18px;height:18px}
.mlist{overflow:auto;scrollbar-width:none;display:flex;flex-direction:column;gap:9px}
.mrow{display:flex;align-items:center;gap:11px;background:var(--bg);border:1.5px solid var(--line);border-radius:14px;padding:10px 12px;text-align:left;width:100%}
.mrow.on{border-color:var(--blue);background:var(--soft)}
.mcover{width:46px;height:46px;border-radius:10px;background:var(--surface);border:1px solid var(--line);display:grid;place-items:center;overflow:hidden;flex-shrink:0}.mcover .sticker{width:82%;height:82%}
.mwords{flex:1;min-width:0}.mwords b{font-size:13px;font-weight:700;display:block;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.mwords span{font-size:11px;color:var(--muted);display:block;margin-top:2px}
.pick{width:23px;height:23px;border-radius:50%;border:1.5px solid var(--line);display:grid;place-items:center;flex-shrink:0;background:var(--surface)}.pick svg{width:14px;height:14px;color:#fff;opacity:0}.pick.checked{background:var(--blue);border-color:var(--blue)}.pick.checked svg{opacity:1}
.sheet-foot{display:flex;align-items:center;gap:12px;margin-top:15px;padding-top:14px;border-top:1px solid var(--line)}.sel-count{font-size:13px;color:var(--muted);font-weight:550}.sel-count b{color:var(--blue);font-weight:750}.sheet-foot .primary{flex:1}
/* 回收站 */
.retention{display:flex;align-items:center;gap:9px;background:var(--soft);border-radius:14px;padding:12px 13px;margin-bottom:18px}.retention svg{width:18px;height:18px;color:var(--blue);flex-shrink:0}.retention span{font-size:12px;font-weight:550;color:var(--ink);line-height:17px}
.section-title{font-size:13px;font-weight:700;color:var(--muted);margin:0 2px 9px}
.section-card{background:var(--surface);border:1px solid var(--line);border-radius:15px;padding:4px 12px;margin-bottom:18px}
.rrow{display:flex;align-items:center;gap:11px;padding:11px 0}.rrow+.rrow{border-top:1px solid var(--line)}
.rcover{width:46px;height:46px;border-radius:11px;flex-shrink:0;display:grid;place-items:center;overflow:hidden}
.thumb{width:46px;height:46px;border-radius:11px;background:var(--track);display:grid;place-items:center;overflow:hidden}.thumb .sticker{width:82%;height:82%}
.sec-icon{width:46px;height:46px;border-radius:11px;background:var(--soft);color:var(--blue);display:grid;place-items:center}.sec-icon svg{width:21px;height:21px}
.rwords{flex:1;min-width:0}.rwords b{font-size:13px;font-weight:700;display:block;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.rwords span{font-size:11px;color:var(--muted);display:block;margin-top:3px}.rwords span.urgent{color:var(--danger);font-weight:600}
.restore{height:34px;padding:0 12px;border-radius:9px;background:var(--soft);color:var(--blue);font-size:12px;font-weight:700;flex-shrink:0}.restore svg{width:15px;height:15px}
.clear-bin{width:100%;height:44px;border-radius:12px;color:var(--danger);font-size:13px;font-weight:650;border:1px solid var(--line);background:var(--surface);margin-top:2px}.clear-bin svg{width:17px;height:17px}
.empty-bin{display:flex;flex-direction:column;align-items:center;text-align:center;padding:70px 20px;gap:6px}.big-icon{width:72px;height:72px;border-radius:20px;background:var(--soft);color:var(--blue);display:grid;place-items:center;margin-bottom:12px}.big-icon svg{width:34px;height:34px}.empty-bin b{font-size:18px;font-weight:750}.empty-bin p{font-size:12px;color:var(--muted);margin:0;line-height:19px}
@keyframes spin{to{transform:rotate(360deg)}}
'''

def wrap(label, phone_html):
 return f'<div class="phone-wrap"><h3>{label}</h3>{phone_html}</div>'

board = f'''<!doctype html><html lang="zh-CN"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>咻咿 · 记录类界面美术稿</title><style>{css}</style><body><div class="board"><h1>咻咿 · 记录类界面美术稿</h1><div class="sub">批量提取 / 合并提取记录 / 回收站 · 390 × 844 基准 · 沿用整体蓝色令牌与线性图标 · 数据均为示例</div><div class="row-label">浅色</div><div class="phones">{wrap('01 / 批量提取 · 队列与汇总入口', batch_phone())}{wrap('02 / 合并提取记录 · 可选记录卡', merge_phone())}{wrap('03 / 回收站 · 分组与恢复', recycle_phone())}</div><div class="row-label">深色 / 空态</div><div class="phones">{wrap('04 / 批量提取 · 深色', batch_phone(True))}{wrap('05 / 回收站 · 深色', recycle_phone(True))}{wrap('06 / 回收站 · 空态', recycle_phone(empty=True))}</div></div></body></html>'''
(p / 'index.html').write_text(board, encoding='utf8')

solo_css = css + 'body{background:#e9edf5;margin:0}.phone{margin:0;box-shadow:none;border-radius:0}'
for name, ph in [('batch', batch_phone()), ('merge', merge_phone()), ('recycle', recycle_phone()), ('recycle-empty', recycle_phone(empty=True))]:
 solo = f'<!doctype html><html lang="zh-CN"><meta charset="utf-8"><title>{name}</title><style>{solo_css}</style><body>{ph}</body></html>'
 (p / f'{name}.html').write_text(solo, encoding='utf8')
print('written', p / 'index.html', '+ solo pages')
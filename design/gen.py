# Generates the three prototypes (each a self-contained HTML file; screens switch via tabs).
SCREENS = ["Home","Projects","Editor","Timeline","Audio","Effects","Text","Export"]

def clips(n=7, cls="clip"):
    cols=["#3b82f6","#8b5cf6","#06b6d4","#f59e0b","#ec4899","#10b981","#ef4444"]
    w=[90,60,120,70,100,80,110]
    return "".join(f'<div class="{cls}" style="width:{w[i]}px;--c:{cols[i%7]}"><i></i><i></i><i></i></div>' for i in range(n))

def wave(n=60):
    import math
    return "".join(f'<b style="height:{8+int(abs(math.sin(i*0.7)*math.cos(i*0.23))*28)}px"></b>' for i in range(n))

def page(title, css, body_fn):
    tabs="".join(f'<button onclick="show({i})" id="t{i}">{s}</button>' for i,s in enumerate(SCREENS))
    scr="".join(f'<section class="screen" id="s{i}">{body_fn(s)}</section>' for i,s in enumerate(SCREENS))
    return f'''<!doctype html><html><head><meta charset="utf-8"><title>ClipForge — {title}</title>
<meta name="viewport" content="width=device-width"><style>{css}</style></head><body>
<nav class="tabs">{tabs}</nav><div class="phone">{scr}</div>
<script>function show(i){{document.querySelectorAll('.screen').forEach((e,j)=>e.classList.toggle('on',i==j));document.querySelectorAll('.tabs button').forEach((e,j)=>e.classList.toggle('a',i==j));location.hash=i}}
show(+location.hash.slice(1)||0)</script></body></html>'''

COMMON='''*{box-sizing:border-box;margin:0;padding:0}body{background:#0a0a0c;display:flex;flex-direction:column;align-items:center;font-family:system-ui,sans-serif;min-height:100vh;padding:8px}
.tabs{display:flex;gap:4px;margin-bottom:8px;flex-wrap:wrap;justify-content:center}.tabs button{background:#222;color:#aaa;border:0;padding:4px 10px;border-radius:12px;font-size:12px;cursor:pointer}.tabs .a{background:#fff;color:#000}
.phone{width:390px;height:800px;border-radius:28px;overflow:hidden;position:relative;border:6px solid #1c1c20}.screen{display:none;position:absolute;inset:0;flex-direction:column;overflow:hidden}.screen.on{display:flex}'''

# ---------- A. DARK PRO ----------
CSS_A=COMMON+'''
:root{--bg:#0e0f13;--p:#16181e;--p2:#1e2129;--t:#e8eaf0;--m:#7b8294;--a:#4f9dff;--l:#2a2e38}
.phone{background:var(--bg);color:var(--t);font-size:12px;font-family:Inter,system-ui,sans-serif}
.top{height:44px;display:flex;align-items:center;padding:0 12px;gap:8px;border-bottom:1px solid var(--l);font-weight:600}.top .sp{flex:1}
.btn{background:var(--a);color:#001;padding:5px 12px;border-radius:6px;font-weight:700;font-size:11px}.ghost{background:var(--p2);color:var(--t)}
.card{background:var(--p);border:1px solid var(--l);border-radius:8px;padding:10px;margin:8px 12px}
.row{display:flex;gap:8px;align-items:center}.grid{display:grid;grid-template-columns:1fr 1fr;gap:8px;margin:8px 12px}
.thumb{height:90px;border-radius:6px;background:linear-gradient(135deg,#1f3a5f,#4f9dff44)}
.prev{margin:8px 12px;height:200px;background:#000;border-radius:6px;display:flex;align-items:center;justify-content:center;color:var(--m);position:relative}
.tl{background:var(--p);border-top:1px solid var(--l);padding:6px 0;position:relative;overflow:hidden}.ph{position:absolute;left:150px;top:0;bottom:0;width:2px;background:#ff5a5f}
.trk{display:flex;gap:2px;height:34px;margin:3px 0 3px 40px}.clip{height:100%;background:var(--c);opacity:.85;border-radius:4px;display:flex;overflow:hidden}.clip i{flex:1;border-right:1px solid #0006}
.aclip{height:100%;background:#12372f;border-radius:4px;display:flex;align-items:center;gap:1px;padding:0 3px;width:360px}.aclip b{width:2px;background:#34d399}
.tools{display:flex;gap:2px;padding:6px;background:var(--p);border-top:1px solid var(--l);justify-content:space-around}.tools span{color:var(--m);font-size:10px;text-align:center;padding:4px 6px}.tools .on{color:var(--a)}
.sl{margin:10px 12px}.sl div{height:4px;background:var(--l);border-radius:2px;margin-top:6px;position:relative}.sl div:after{content:"";position:absolute;left:0;width:60%;height:100%;background:var(--a);border-radius:2px}
.chips{display:flex;gap:6px;margin:8px 12px;flex-wrap:wrap}.chip{padding:5px 10px;border:1px solid var(--l);border-radius:14px;color:var(--m)}.chip.s{border-color:var(--a);color:var(--a)}
.lab{color:var(--m);font-size:10px;text-transform:uppercase;letter-spacing:.08em;margin:10px 12px 0}
'''
def body_a(s):
    top=lambda t,r='':f'<div class="top"><span>‹</span><span>{t}</span><span class="sp"></span>{r}</div>'
    if s=="Home": return top("ClipForge",'<span class="btn">+ New</span>')+f'<div class="lab">Quick import</div><div class="grid"><div class="card">🎞 Video</div><div class="card">🖼 Image</div><div class="card">🎵 Audio</div><div class="card">📖 Help</div></div><div class="lab">Recent</div><div class="grid"><div><div class="thumb"></div>Trip.cf · 0:48</div><div><div class="thumb"></div>Promo.cf · 1:12</div></div><div class="lab">Drafts</div><div class="card">Untitled 3 · edited 2h ago</div>'
    if s=="Projects": return top("Projects",'<span class="btn ghost">Sort</span>')+'<div class="grid">'+''.join(f'<div class="card"><div class="thumb"></div>Project {i}<div style="color:var(--m)">00:{10+i*7} · 1080p</div></div>' for i in range(6))+'</div>'
    if s=="Editor": return top("Trip.cf",'<span class="btn">Export</span>')+'<div class="prev">▶ Preview 16:9</div><div class="row" style="margin:0 12px;color:var(--m)"><span>00:12.4 / 00:48</span><span class="sp" style="flex:1"></span><span>⟲ ⟳ ✂</span></div><div class="tl"><div class="ph"></div><div class="trk">'+clips()+'</div><div class="trk"><div class="aclip">'+wave(90)+'</div></div></div><div class="tools"><span class="on">Edit</span><span>Audio</span><span>Text</span><span>Effects</span><span>Trans.</span><span>Ratio</span></div>'
    if s=="Timeline": return top("Timeline",'<span class="chip s">Snap</span>')+'<div class="prev" style="height:120px">▶</div><div class="tl" style="flex:1"><div class="ph"></div>'+''.join(f'<div class="trk">{clips(5)}</div>' for _ in range(2))+'<div class="trk"><div class="clip" style="width:140px;--c:#f59e0b">T Title</div></div><div class="trk"><div class="aclip">'+wave(90)+'</div></div><div class="trk"><div class="aclip" style="width:200px">'+wave(50)+'</div></div></div><div class="tools"><span>Split</span><span>Trim</span><span>Dup</span><span>Delete</span><span>Speed</span></div>'
    if s=="Audio": return top("Audio studio")+'<div class="card"><b>Background music</b><div class="aclip" style="width:auto;height:50px;margin-top:6px">'+wave(70)+'</div></div><div class="sl">Volume<div></div></div><div class="sl">Fade in<div></div></div><div class="sl">Fade out<div></div></div><div class="chips"><span class="chip s">Music</span><span class="chip">Voice-over ●</span><span class="chip">Extract</span><span class="chip">Mute</span></div>'
    if s=="Effects": return top("Effects")+'<div class="prev" style="height:160px">▶</div><div class="chips"><span class="chip s">Adjust</span><span class="chip">Filters</span><span class="chip">Blur</span><span class="chip">Vignette</span></div>'+''.join(f'<div class="sl">{n}<div></div></div>' for n in ["Brightness","Contrast","Saturation","Exposure","Temperature","Tint"])
    if s=="Text": return top("Text")+'<div class="prev" style="height:150px;color:#fff;font-size:22px;font-weight:800">Hello World</div><div class="card">Hello World</div><div class="chips"><span class="chip s">Inter</span><span class="chip">Serif</span><span class="chip">Mono</span></div><div class="chips"><span class="chip s">Fade</span><span class="chip">Slide</span><span class="chip">Scale</span><span class="chip">Typewriter</span></div><div class="sl">Size<div></div></div><div class="sl">Opacity<div></div></div>'
    if s=="Export": return top("Export")+'<div class="lab">Resolution</div><div class="chips"><span class="chip">720p</span><span class="chip s">1080p</span><span class="chip">1440p</span><span class="chip">4K</span></div><div class="lab">Frame rate</div><div class="chips"><span class="chip">24</span><span class="chip s">30</span><span class="chip">60</span></div><div class="lab">Codec</div><div class="chips"><span class="chip s">H.264</span><span class="chip">H.265</span></div><div class="sl">Bitrate 12 Mbps<div></div></div><div class="card">Estimated size 68 MB</div><div style="flex:1"></div><div class="card" style="text-align:center" ><span class="btn">Export MP4</span></div>'

# ---------- B. MINIMAL STUDIO ----------
CSS_B=COMMON+'''
.phone{background:#fafaf7;color:#1b1b1f;font-family:"Helvetica Neue",system-ui,sans-serif;font-size:14px}
.top{height:60px;display:flex;align-items:center;padding:0 20px;gap:10px;font-size:20px;font-weight:600}.sp{flex:1}
.btn{background:#1b1b1f;color:#fff;padding:12px 22px;border-radius:26px;font-weight:600;font-size:14px}.ghost{background:#ecebe6;color:#1b1b1f}
.card{background:#fff;border-radius:20px;padding:18px;margin:10px 20px;box-shadow:0 2px 12px #0001}
.grid{display:grid;grid-template-columns:1fr 1fr;gap:14px;margin:10px 20px}.thumb{height:110px;border-radius:16px;background:linear-gradient(135deg,#e8e4da,#cfd8d0);margin-bottom:6px}
.prev{margin:10px 20px;height:210px;background:#1b1b1f;border-radius:20px;display:flex;align-items:center;justify-content:center;color:#fff;font-size:30px}
.tl{margin:10px 20px;background:#fff;border-radius:20px;padding:14px 0 14px 14px;position:relative;overflow:hidden}.ph{position:absolute;left:120px;top:0;bottom:0;width:2px;background:#e4572e}
.trk{display:flex;gap:4px;height:46px;margin:6px 0}.clip{height:100%;background:var(--c);opacity:.7;border-radius:10px}.clip i{display:none}
.aclip{height:100%;background:#e8efe6;border-radius:10px;display:flex;align-items:center;gap:2px;padding:0 8px;width:360px}.aclip b{width:3px;background:#5b8a5b;border-radius:2px}
.tools{display:flex;justify-content:space-around;padding:14px;background:#fff;border-radius:26px 26px 0 0;box-shadow:0 -4px 20px #0001;margin-top:auto}.tools span{color:#888;font-size:12px}.tools .on{color:#1b1b1f;font-weight:700}
.sl{margin:18px 24px}.sl div{height:6px;background:#e4e2db;border-radius:3px;margin-top:10px;position:relative}.sl div:after{content:"";position:absolute;width:55%;height:100%;background:#1b1b1f;border-radius:3px}
.chips{display:flex;gap:10px;margin:12px 20px;flex-wrap:wrap}.chip{padding:10px 16px;background:#ecebe6;border-radius:20px}.chip.s{background:#1b1b1f;color:#fff}.lab{margin:16px 24px 0;color:#888;font-size:12px}
'''
def body_b(s):
    top=lambda t,r='':f'<div class="top"><span>‹</span><span>{t}</span><span class="sp"></span>{r}</div>'
    if s=="Home": return top("ClipForge")+'<div class="card" style="text-align:center;padding:36px"><div style="font-size:40px">＋</div>Start a new project</div><div class="chips"><span class="chip">🎞 Video</span><span class="chip">🖼 Image</span><span class="chip">🎵 Audio</span></div><div class="lab">Recent</div><div class="grid"><div><div class="thumb"></div>Trip</div><div><div class="thumb"></div>Promo</div></div>'
    if s=="Projects": return top("Projects")+'<div class="grid">'+''.join(f'<div><div class="thumb"></div>Project {i}</div>' for i in range(6))+'</div>'
    if s=="Editor": return top("Trip",'<span class="btn">Export</span>')+'<div class="prev">▶</div><div class="tl"><div class="ph"></div><div class="trk">'+clips(5)+'</div></div><div class="tools"><span class="on">Clips</span><span>Audio</span><span>Text</span><span>Effects</span></div>'
    if s=="Timeline": return top("Timeline")+'<div class="tl" style="flex:1"><div class="ph"></div>'+''.join(f'<div class="trk">{clips(5)}</div>' for _ in range(2))+'<div class="trk"><div class="aclip">'+wave(70)+'</div></div></div><div class="tools"><span>Split</span><span>Trim</span><span>Delete</span></div>'
    if s=="Audio": return top("Music")+'<div class="card"><div class="aclip" style="width:auto;height:70px">'+wave(50)+'</div></div><div class="sl">Volume<div></div></div><div class="sl">Fade in<div></div></div><div class="chips"><span class="chip s">Music</span><span class="chip">Record voice</span></div>'
    if s=="Effects": return top("Look")+'<div class="prev" style="height:160px">▶</div><div class="chips"><span class="chip s">Original</span><span class="chip">Warm</span><span class="chip">Cinema</span><span class="chip">B&W</span></div><div class="sl">Brightness<div></div></div><div class="sl">Contrast<div></div></div>'
    if s=="Text": return top("Text")+'<div class="prev" style="height:150px;font-size:26px">Hello</div><div class="card">Hello</div><div class="chips"><span class="chip s">Fade</span><span class="chip">Slide</span><span class="chip">Scale</span></div><div class="sl">Size<div></div></div>'
    if s=="Export": return top("Export")+'<div class="lab">Quality</div><div class="chips"><span class="chip">720p</span><span class="chip s">1080p</span><span class="chip">4K</span></div><div class="card">About 68 MB</div><div style="flex:1"></div><div style="margin:20px;text-align:center"><span class="btn" style="display:block">Export video</span></div>'

# ---------- C. CREATIVE MOTION ----------
CSS_C=COMMON+'''
.phone{background:radial-gradient(circle at 20% 0,#3b0f6b,#120726 60%);color:#fff;font-family:"Trebuchet MS",system-ui,sans-serif;font-size:13px}
@keyframes pulse{0%,100%{transform:scale(1)}50%{transform:scale(1.06)}}@keyframes flow{to{background-position:200% 0}}
.top{height:54px;display:flex;align-items:center;padding:0 16px;gap:10px;font-weight:800;font-size:17px}.sp{flex:1}
.btn{background:linear-gradient(90deg,#ff3d81,#ff9a3d,#ff3d81);background-size:200%;animation:flow 3s linear infinite;color:#fff;padding:9px 18px;border-radius:18px;font-weight:800}.ghost{background:#ffffff22;animation:none}
.card{background:#ffffff14;backdrop-filter:blur(8px);border:1px solid #ffffff22;border-radius:22px;padding:14px;margin:8px 16px}
.grid{display:grid;grid-template-columns:1fr 1fr;gap:12px;margin:8px 16px}.thumb{height:100px;border-radius:20px;background:linear-gradient(135deg,#7c3aed,#ec4899,#f59e0b);animation:pulse 4s infinite}
.prev{margin:8px 16px;height:200px;background:linear-gradient(135deg,#1d0b3a,#3b0f6b);border:2px solid #ff3d81;border-radius:22px;display:flex;align-items:center;justify-content:center;font-size:32px}
.tl{padding:10px 0 10px 16px;position:relative;overflow:hidden;background:#00000040}.ph{position:absolute;left:130px;top:0;bottom:0;width:3px;background:linear-gradient(#ff3d81,#ff9a3d);box-shadow:0 0 10px #ff3d81}
.trk{display:flex;gap:3px;height:40px;margin:4px 0}.clip{height:100%;background:linear-gradient(135deg,var(--c),#ffffff55);border-radius:14px}.clip i{display:none}
.aclip{height:100%;background:#ffffff18;border-radius:14px;display:flex;align-items:center;gap:2px;padding:0 6px;width:360px}.aclip b{width:3px;background:linear-gradient(#22d3ee,#a78bfa);border-radius:2px}
.tools{display:flex;justify-content:space-around;padding:10px;margin:8px 16px;background:#ffffff18;border-radius:24px;margin-top:auto}.tools span{color:#cbb;font-size:11px}.tools .on{color:#fff;font-weight:800;text-shadow:0 0 8px #ff3d81}
.sl{margin:14px 20px}.sl div{height:8px;background:#ffffff22;border-radius:4px;margin-top:8px;position:relative}.sl div:after{content:"";position:absolute;width:62%;height:100%;background:linear-gradient(90deg,#22d3ee,#a78bfa,#ff3d81);border-radius:4px}
.chips{display:flex;gap:8px;margin:10px 16px;flex-wrap:wrap}.chip{padding:8px 14px;background:#ffffff1a;border-radius:18px}.chip.s{background:linear-gradient(90deg,#7c3aed,#ec4899)}.lab{margin:12px 20px 0;color:#d8b4fe;font-size:11px;text-transform:uppercase}
'''
def body_c(s):
    top=lambda t,r='':f'<div class="top"><span>‹</span><span>{t}</span><span class="sp"></span>{r}</div>'
    if s=="Home": return top("ClipForge ✦",'<span class="btn">New</span>')+'<div class="card" style="background:linear-gradient(135deg,#7c3aed,#ec4899);height:110px;font-size:20px;font-weight:800;display:flex;align-items:center;justify-content:center">Create something ✦</div><div class="chips"><span class="chip">🎞 Video</span><span class="chip">🖼 Image</span><span class="chip">🎵 Audio</span></div><div class="lab">Recent</div><div class="grid"><div><div class="thumb"></div>Trip</div><div><div class="thumb"></div>Promo</div></div>'
    if s=="Projects": return top("Projects")+'<div class="grid">'+''.join(f'<div><div class="thumb"></div>Project {i}</div>' for i in range(6))+'</div>'
    if s=="Editor": return top("Trip",'<span class="btn">Export</span>')+'<div class="prev">▶</div><div class="tl"><div class="ph"></div><div class="trk">'+clips(5)+'</div><div class="trk"><div class="aclip">'+wave(70)+'</div></div></div><div class="tools"><span class="on">Edit</span><span>Audio</span><span>Text</span><span>FX</span><span>Trans.</span></div>'
    if s=="Timeline": return top("Timeline")+'<div class="tl" style="flex:1"><div class="ph"></div>'+''.join(f'<div class="trk">{clips(5)}</div>' for _ in range(3))+'<div class="trk"><div class="aclip">'+wave(70)+'</div></div></div><div class="tools"><span>Split</span><span>Trim</span><span>Dup</span><span>Del</span></div>'
    if s=="Audio": return top("Audio")+'<div class="card"><div class="aclip" style="width:auto;height:60px">'+wave(55)+'</div></div><div class="sl">Volume<div></div></div><div class="sl">Fade<div></div></div><div class="chips"><span class="chip s">Music</span><span class="chip">● Voice</span></div>'
    if s=="Effects": return top("FX")+'<div class="prev" style="height:150px">▶</div><div class="chips"><span class="chip s">Neon</span><span class="chip">Retro</span><span class="chip">Cinema</span><span class="chip">Mono</span></div><div class="sl">Brightness<div></div></div><div class="sl">Saturation<div></div></div>'
    if s=="Text": return top("Text")+'<div class="prev" style="height:140px;font-size:28px;font-weight:900;background:linear-gradient(90deg,#22d3ee,#ec4899);-webkit-background-clip:text;color:transparent">Hello!</div><div class="chips"><span class="chip s">Pop</span><span class="chip">Slide</span><span class="chip">Type</span></div><div class="sl">Size<div></div></div>'
    if s=="Export": return top("Export")+'<div class="chips"><span class="chip">720p</span><span class="chip s">1080p</span><span class="chip">4K</span></div><div class="chips"><span class="chip">24</span><span class="chip s">30</span><span class="chip">60</span></div><div class="card">≈ 68 MB</div><div style="flex:1"></div><div style="margin:16px;text-align:center"><span class="btn" style="display:block;padding:14px">Export ✦</span></div>'

for name,css,fn in [("A_dark_pro",CSS_A,body_a),("B_minimal_studio",CSS_B,body_b),("C_creative_motion",CSS_C,body_c)]:
    open(f"prototypes/{name}.html","w").write(page(name,css,fn))
print("ok")

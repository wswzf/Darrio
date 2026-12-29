"""从原创矢量源导出供站点使用的透明背景图标。"""
from pathlib import Path
from playwright.sync_api import sync_playwright
import os
root=Path(__file__).resolve().parents[1]
os.chdir(root)
with sync_playwright() as pw:
    browser=pw.chromium.launch(headless=True,args=['--disable-background-networking','--disable-sync'])
    page=browser.new_page(viewport={'width':512,'height':512},device_scale_factor=1)
    page.route('http*://**/*',lambda r:r.abort())
    svg=(root/'site/darrio.svg').read_text('utf8')
    page.set_content('<style>html,body{background:transparent;margin:0}svg{display:block}</style>'+svg)
    page.locator('svg').screenshot(path='docs/Darrio-icon.png',omit_background=True)
    browser.close()

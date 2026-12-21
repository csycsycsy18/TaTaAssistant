import os,tempfile,threading,time
from pathlib import Path
from playwright.sync_api import sync_playwright
import uvicorn
with tempfile.TemporaryDirectory() as folder:
    assert not os.getenv('MYSQL_HOST')
    os.environ.update(DB_FILE=folder+'/test.db',EDITOR_KEY='review123')
    from main import app
    server=uvicorn.Server(uvicorn.Config(app,host='127.0.0.1',port=18763,log_level='error'))
    thread=threading.Thread(target=server.run,daemon=True)
    thread.start()
    for i in range(100):
        if server.started:break
        time.sleep(.1)
    url='http://127.0.0.1:18763'
    with sync_playwright() as pw:
        firefox=os.getenv('TEST_BROWSER')=='firefox'
        b=pw.firefox.launch(headless=True) if firefox else pw.chromium.launch(channel='msedge',headless=True)
        print('Firefox' if firefox else 'Edge',b.version)
        pc=b.new_page(viewport={'width':1366,'height':850})
        m=b.new_page(viewport={'width':390,'height':844},is_mobile=not firefox,has_touch=True)
        for page in [pc,m]:
            page.set_default_timeout(5000)
            page.on('pageerror',lambda e:print(e))
            page.goto(url)
        api=pc.request
        path=url+'/api/guides'
        h={'X-Key':'review123'}
        assert api.get(path).json()==[]
        assert api.get(path+'?editor=true',headers={'X-Key':'bad'}).status==403
        rows=api.get(path+'?editor=true',headers=h).json()
        assert len(rows)==24
        def put(i,c):
            return api.put(path+'/'+str(i),headers=h,data=dict(cells=c,version=1,publish=True)).status
        assert put(2,rows[1]['cells'])==422
        assert put(1,['?']*25)==422
        forms=api.get(url+'/api/forms')
        assert forms.headers['content-encoding']=='gzip'
        catalog=forms.json()
        a=next(iter(catalog))
        other=next(k for k in catalog if k!=a and catalog[k][1]==catalog[a][1])
        assert '重复进化链' in api.put(path+'/1',headers=h,data=dict(cells=[a,other]+[None]*23,version=1,publish=True)).json()['detail']
        assert put(1,[a]*16+[None]*9)==422
        assert put(1,[None]*25)==422
        assert put(1,[a]*24)==422
        assert put(1,['invalid']+[None]*24)==422
        print('PASS draft isolation, authentication, seed, unknown, overflow, duplicate')
        def click(p,s):p.get_by_text(s,exact=True).filter(visible=True).first.click()
        for page in (pc,m):
            click(page,'臭臭图鉴')
            page.locator('.zgrid article').first.wait_for()
            assert page.locator('.zgrid article').count()==72
            page.wait_for_function("Array.from(document.querySelectorAll('.zgrid img')).every(i=>i.naturalWidth>0)")
            page.get_by_label('臭臭类型').select_option('首领')
            assert page.locator('.zgrid article').count()==31
            page.get_by_label('臭臭类型').select_option('普通')
            page.get_by_placeholder('搜索臭臭或技能名称').fill('扔人以鱼')
            page.locator('.zskill b').first.wait_for()
            assert page.locator('.zbook').evaluate('e=>e.scrollWidth<=e.clientWidth')
            click(page,'关闭')
        click(m,'评论建议')
        m.locator('textarea').fill('希望优化搜索')
        click(m,'提交建议')
        m.get_by_text('建议已提交').wait_for()
        click(m,'关闭')
        assert api.get(url+'/api/suggestions').status==403
        assert api.post(url+'/api/suggestions',data={'text':' '}).status==422
        prefix='ff-' if firefox else ''
        m.locator('.hero').wait_for()
        m.screenshot(path=prefix+'phone-home.png',full_page=True)
        pc.screenshot(path=prefix+'desktop-home.png',full_page=True)
        m.locator('.families button').first.click()
        assert m.locator('.cards button').count()>1
        click(m,'关闭')
        click(pc,'管理员登录')
        pc.locator('[type=password]').fill('review123')
        click(pc,'进入工作台')
        click(pc,'评论建议')
        pc.get_by_text('希望优化搜索').wait_for()
        click(pc,'处理完成')
        pc.get_by_text('已处理',exact=True).wait_for()
        click(pc,'关闭')
        click(pc,'投放攻略')
        pc.get_by_text('确认投放').wait_for()
        click(pc,'返回核对')
        for w in (320,360,390,430,768,851,1024,1366):
            pc.set_viewport_size({'width':w,'height':850})
            pc.locator('main .grid').wait_for()
            assert pc.evaluate('document.body.scrollWidth<=innerWidth'),w
        pc.locator('.overview button').nth(1).click()
        click(pc,'下一待核格')
        assert pc.locator('.picked').inner_text()=='待核'
        click(pc,'按图选塔')
        pc.get_by_placeholder('搜索塔塔名称').fill(catalog[a][0])
        pc.locator('.cards button').first.click()
        assert pc.locator('.picked img').get_attribute('alt')==catalog[a][0]
        click(pc,'刷新列表')
        pc.wait_for_timeout(300)
        pc.locator('.overview button').first.click()
        pc.locator('nav button').first.click()
        pc.screenshot(path='workbench.png' if not firefox else 'ff-workbench.png',full_page=True)
        if firefox:
            click(pc,'投放攻略')
            click(pc,'确认投放')
            pc.get_by_text('已投放第',exact=False).wait_for()
        else:
            click(pc,'发布攻略')
            pc.get_by_text('攻略已发布',exact=True).wait_for()
        assert put(1,rows[0]['cells'])==409
        click(m,'刷新列表')
        m.locator('main .grid').wait_for()
        for w in (320,360,414,768,390):
            m.set_viewport_size({'width':w,'height':844})
            assert m.evaluate('document.body.scrollWidth<=innerWidth'),w
        m.get_by_placeholder('输入关卡 1–80').fill('1.5')
        m.get_by_text('请输入 1 至 80 的整数').wait_for()
        click(m,'塔塔图鉴')
        m.locator('.cards button').first.click()
        m.get_by_text('同一进化链',exact=False).wait_for()
        click(m,'关闭')
        m.get_by_placeholder('输入关卡 1–80').fill('4')
        m.locator('main .grid button').first.click()
        m.locator('main .grid img').last.wait_for()
        m.screenshot(path='mobile.png' if not firefox else 'ff-mobile.png',full_page=True)
        assert m.evaluate('document.body.scrollWidth<=390')
        m.get_by_placeholder('这里有什么问题？').fill('请核对本格的塔塔形态')
        click(m,'提交纠错')
        m.get_by_text('纠错已提交').wait_for()
        click(pc,'刷新列表')
        pc.get_by_text('标记已处理').wait_for()
        pc.screenshot(path='pc.png' if not firefox else 'ff-pc.png',full_page=True)
        click(pc,'标记已处理')
        pc.get_by_text('暂无反馈').wait_for()
        assert api.post(url+'/api/notes/1/resolve',headers=h).status==404
        assert api.post(path+'/1/notes',data={'text':' '}).status==422
        assert api.post(path+'/2/notes',data={'text':'反馈'}).status==404
        click(pc,'投放攻略')
        click(pc,'更新已发布攻略')
        pc.get_by_text('已投放第',exact=False).wait_for()
        assert api.get(path).json()[0]['version']==3
        click(m,'发布攻略')
        dlg=m.locator('.contribute')
        dlg.locator('input[type=number]').first.fill('42')
        dlg.locator('.cards button').first.click()
        dlg.locator('input[maxlength="240"]').fill('私密审核说明')
        click(m,'提交审核')
        m.get_by_text('已提交，管理员审核通过后',exact=False).wait_for()
        assert api.get(url+'/api/submissions').status==403
        sid=api.get(url+'/api/submissions',headers=h).json()[0]['id']
        review=url+f'/api/submissions/{sid}/review'
        assert api.post(review,data={'approve':True}).status==403
        assert len(api.get(path).json())==1
        pc.locator('header button').filter(has_text='审核投稿').click()
        pc.get_by_text('私密审核说明').wait_for()
        pc.screenshot(path=prefix+'review5.png')
        click(pc,'通过并发布')
        pc.get_by_text('已通过并发布',exact=False).wait_for()
        assert api.post(review,headers=h,data={'approve':True}).status==409
        click(pc,'关闭')
        assert len(api.get(path).json())==2
        click(m,'刷新列表')
        m.get_by_label('按章节筛选').select_option('42')
        m.locator('main section h2').filter(has_text='42').wait_for()
        body={'chapter':42,'start':1,'end':2,'cells':rows[0]['cells']}
        assert api.post(url+'/api/submissions',data=dict(body,published=True)).status==422
        assert api.post(url+'/api/submissions',data=body).status==201
        pc.locator('header button').filter(has_text='审核投稿').click()
        click(pc,'拒绝投稿')
        pc.get_by_text('已拒绝',exact=False).wait_for()
        click(pc,'关闭')
        assert len(api.get(path).json())==2
        click(pc,'退出')
        pc.get_by_role('button',name='管理员登录',exact=True).wait_for()
        assert pc.locator('.overview').count()==0
        print('PASS catalog, filters, picker, logout, gzip, limits, invalid feedback')
        print('PASS publish, stale update, mobile lookup, width, feedback, resolution')
        b.close()
    server.should_exit=True
    thread.join(5)

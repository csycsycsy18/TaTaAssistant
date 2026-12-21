import os,json,sqlite3,secrets
from contextlib import contextmanager
from fastapi import FastAPI,Header,HTTPException
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel,Field

app=FastAPI(title="塔塔攻略站")
from fastapi.middleware.gzip import GZipMiddleware
from fastapi.responses import Response
app.add_middleware(GZipMiddleware, minimum_size=1024)
forms,seed=json.load(open("seed.json",encoding="utf-8"))
catalog_bytes=json.dumps(forms,ensure_ascii=False).encode()
mysql=os.getenv("MYSQL_HOST")
secret=os.environ["EDITOR_KEY"]
assert len(secret)>=8
cache=None
if os.getenv("REDIS_URL"):
    import redis
    cache=redis.Redis.from_url(os.environ["REDIS_URL"],socket_timeout=1,decode_responses=True)

@contextmanager
def db():
    if mysql:
        import pymysql
        con=pymysql.connect(host=mysql,port=int(os.getenv('MYSQL_PORT','3306')),user='tata',password=os.environ['MYSQL_PASSWORD'],database='tata',charset='utf8mb4')
    else:
        con=sqlite3.connect(os.getenv('DB_FILE','demo.db'))
        con.execute('PRAGMA foreign_keys=ON')
    try:
        cur=con.cursor()
        def query(sql,*args):
            cur.execute(sql.replace('?','%s') if mysql else sql,args)
            return cur
        yield query
        con.commit()
    except Exception:
        con.rollback()
        raise
    finally:
        con.close()

with db() as q:
    for statement in open('schema.sql').read().split(';'):
        if statement.strip(): q(statement if mysql else statement.replace('INT PRIMARY KEY AUTO_INCREMENT','INTEGER PRIMARY KEY'))
    if not mysql:
        q('CREATE INDEX IF NOT EXISTS guide_lookup ON guide(published,chapter,start_no)')
        q('CREATE INDEX IF NOT EXISTS pending_notes ON feedback(done,id)')
    if not q('SELECT count(*) FROM guide').fetchone()[0]:
        for i,(stage,cells) in enumerate(seed):
            end=seed[i+1][0]-1 if i+1<len(seed) else 80
            q('INSERT INTO guide VALUES(?,?,?,?,?,?,?)',i+1,41,stage,end,json.dumps(cells),0,1)

def auth(key):
    if not secrets.compare_digest(key.encode(),secret.encode()):
        raise HTTPException(403,'编辑口令不正确')

@app.get('/api/forms')
def catalog():
    if cache:
        try:
            hit=cache.get('tata:forms:v1')
            if hit:return json.loads(hit)
            cache.setex('tata:forms:v1',3600,json.dumps(forms))
        except redis.RedisError:pass
    return Response(catalog_bytes,media_type="application/json",headers={"X-Catalog":"memory"})

@app.get('/api/guides')
def guides(editor:bool=False,x_key:str=Header('')):
    if editor:auth(x_key)
    with db() as q:
        rows=q('SELECT * FROM guide '+('' if editor else 'WHERE published=1 ')+'ORDER BY chapter,start_no').fetchall()
        notes={}
        if editor:
            for i,g,msg in q('SELECT id,guide_id,body FROM feedback WHERE done=0 ORDER BY id DESC').fetchall():
                notes.setdefault(g,[]).append(dict(id=i,text=msg))
        return [dict(id=i,chapter=c,start=s,end=e,cells=json.loads(data),published=bool(p),version=v,notes=notes.get(i,[])) for i,c,s,e,data,p,v in rows]

class Edit(BaseModel):
    cells:list[str|None]
    publish:bool
    version:int

def check_cells(cells,publish):
    ids=[x for x in cells if x is not None]
    if len(cells)!=25 or not 1<=len(ids)<=15 or any(x not in forms and x!='?' for x in ids):
        raise HTTPException(422,'请检查格子和上阵数量')
    known=[forms[x][1] for x in ids if x!='?']
    if publish and ('?' in ids or len(set(known))!=len(ids)):
        raise HTTPException(422,'存在未知塔塔或重复进化链')

@app.put('/api/guides/{gid}')
def edit(gid:int,item:Edit,x_key:str=Header('')):
    auth(x_key)
    check_cells(item.cells,item.publish)
    with db() as q:
        if not q('UPDATE guide SET cells=?,published=?,version=version+1 WHERE id=? AND version=?',json.dumps(item.cells),int(item.publish),gid,item.version).rowcount:
            raise HTTPException(409,'记录已变化，请刷新后再编辑')
    return {'ok':True}

class Submission(BaseModel):
    model_config={'extra':'forbid'}
    chapter:int=Field(ge=1,le=999,strict=True)
    start:int=Field(ge=1,le=80,strict=True)
    end:int=Field(ge=1,le=80,strict=True)
    cells:list[str|None]=Field(min_length=25,max_length=25)
    memo:str=Field(default='',max_length=240)

@app.post('/api/submissions',status_code=201)
def submit(item:Submission):
    if item.start>item.end:raise HTTPException(422,'结束关不能小于起始关')
    check_cells(item.cells,True)
    with db() as q:
        sid=q('INSERT INTO submission(chapter,start_no,end_no,cells,memo) VALUES(?,?,?,?,?)',
              item.chapter,item.start,item.end,json.dumps(item.cells),item.memo.strip()).lastrowid
    return {'id':sid,'state':'pending'}

@app.get('/api/submissions')
def pending(x_key:str=Header('')):
    auth(x_key)
    with db() as q:
        return [dict(id=i,chapter=c,start=s,end=e,cells=json.loads(data),memo=m,created=str(t))
                for i,c,s,e,data,m,t in q("SELECT id,chapter,start_no,end_no,cells,memo,created_at FROM submission WHERE state='pending' ORDER BY id").fetchall()]

class Decision(BaseModel):
    approve:bool=Field(strict=True)

@app.post('/api/submissions/{sid}/review')
def review(sid:int,item:Decision,x_key:str=Header('')):
    auth(x_key)
    with db() as q:
        state='approved' if item.approve else 'rejected'
        if not q("UPDATE submission SET state=? WHERE id=? AND state='pending'",state,sid).rowcount:
            raise HTTPException(409,'投稿不存在或已处理，请刷新')
        gid=None
        if item.approve:
            c,s,e,data=q('SELECT chapter,start_no,end_no,cells FROM submission WHERE id=?',sid).fetchone()
            check_cells(json.loads(data),True)
            # The state update holds SQLite's writer lock. Lock the last guide on MySQL.
            last=q('SELECT id FROM guide ORDER BY id DESC LIMIT 1'+(' FOR UPDATE' if mysql else '')).fetchone()
            gid=last[0]+1 if last else 1
            q('INSERT INTO guide(id,chapter,start_no,end_no,cells,published,version) VALUES(?,?,?,?,?,1,1)',gid,c,s,e,data)
            q('UPDATE submission SET guide_id=? WHERE id=?',gid,sid)
    return {'state':state,'guide_id':gid}

class Note(BaseModel):
    text:str=Field(min_length=1,max_length=240)

@app.post('/api/guides/{gid}/notes')
def note(gid:int,item:Note):
    if not item.text.strip():raise HTTPException(422,'请填写内容')
    with db() as q:
        if not q('SELECT id FROM guide WHERE id=? AND published=1',gid).fetchone():raise HTTPException(404,'攻略未发布')
        q('INSERT INTO feedback(guide_id,body,done) VALUES(?,?,0)',gid,item.text.strip())
    return {'ok':True}

@app.post('/api/notes/{nid}/resolve')
def resolve(nid:int,x_key:str=Header('')):
    auth(x_key)
    with db() as q:
        if not q('UPDATE feedback SET done=1 WHERE id=? AND done=0',nid).rowcount:raise HTTPException(404,'没有待处理反馈')
    return {'ok':True}

@app.post('/api/suggestions')
def suggest(item:Note):
    if not item.text.strip():raise HTTPException(422,'请填写建议')
    with db() as q:
        q('INSERT INTO suggestion(body) VALUES(?)',item.text.strip())
    return {'ok':True}

@app.get('/api/suggestions')
def suggestions(x_key:str=Header('')):
    auth(x_key)
    with db() as q:
        return [dict(id=i,text=t,done=bool(d),created=str(c)) for i,t,d,c in
                q('SELECT id,body,done,created_at FROM suggestion ORDER BY done,id DESC').fetchall()]

@app.post('/api/suggestions/{sid}/resolve')
def close_suggestion(sid:int,x_key:str=Header('')):
    auth(x_key)
    with db() as q:
        if not q('UPDATE suggestion SET done=1 WHERE id=? AND done=0',sid).rowcount:
            raise HTTPException(404,'该建议已处理或不存在')
    return {'ok':True}

app.mount('/',StaticFiles(directory='web',html=True),name='web')

"""Run only against an isolated, disposable database created for testing."""
import os
assert os.getenv('TATA_TEMP_TEST')=='yes' and os.getenv('MYSQL_HOST') and os.getenv('REDIS_URL')
from main import app,db,cache,secret
from fastapi.testclient import TestClient
client=TestClient(app)
headers={'X-Key':secret}
with db() as q:
    print('SQL',q('SELECT VERSION()').fetchone()[0])
    assert q('SELECT count(*) FROM guide').fetchone()[0]==24
url='/api/guides'
rows=client.get(url+'?editor=true',headers=headers).json()
assert len(rows)==24 and client.get(url).json()==[]
data=dict(cells=rows[0]['cells'],publish=True,version=1)
assert client.put(url+'/1',json=data,headers=headers).status_code==200
assert client.put(url+'/1',json=data,headers=headers).status_code==409
assert len(client.get(url).json())==1
assert client.post(url+'/1/notes',json={'text':'复核位置'}).status_code==200
assert client.post('/api/notes/1/resolve',headers=headers).status_code==200
with db() as q:
    assert q('SELECT done FROM feedback WHERE id=1').fetchone()[0]==1
print('PASS seed, publish, conflict, feedback, resolve')
key='tata:forms:v1'
assert not cache.exists(key)
a=client.get('/api/forms').json()
assert len(a)==264 and 0<cache.ttl(key)<=3600
hits=cache.info()['keyspace_hits']
assert client.get('/api/forms').json()==a and cache.info()['keyspace_hits']>hits
print('PASS catalog cache miss, write, hit. TTL',cache.ttl(key))

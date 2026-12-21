CREATE TABLE bili_channels(uid TEXT PRIMARY KEY,checked TEXT NOT NULL,directory TEXT NOT NULL);
CREATE TABLE bili_collections(uid TEXT NOT NULL REFERENCES bili_channels,id TEXT NOT NULL,name TEXT NOT NULL,PRIMARY KEY(uid,id));
CREATE TABLE bili_videos(bv TEXT PRIMARY KEY,title TEXT NOT NULL,description TEXT,published INTEGER,duration INTEGER,status TEXT NOT NULL,media TEXT,chapter INTEGER,first_stage INTEGER,last_stage INTEGER,boss INTEGER,priority INTEGER);
CREATE TABLE bili_members(uid TEXT NOT NULL,collection TEXT NOT NULL,bv TEXT NOT NULL REFERENCES bili_videos,PRIMARY KEY(uid,collection,bv),FOREIGN KEY(uid,collection) REFERENCES bili_collections(uid,id) ON DELETE CASCADE);
CREATE TABLE bili_runs(bv TEXT PRIMARY KEY REFERENCES bili_videos,hash TEXT NOT NULL,method TEXT NOT NULL,source TEXT NOT NULL);
CREATE TABLE bili_scenes(id INTEGER PRIMARY KEY,bv TEXT NOT NULL REFERENCES bili_runs ON DELETE CASCADE,guide_stage INTEGER NOT NULL REFERENCES guide_stages,begin_sec INTEGER NOT NULL,end_sec INTEGER NOT NULL,evidence_sec INTEGER NOT NULL CHECK(evidence_sec BETWEEN begin_sec AND end_sec),UNIQUE(bv,begin_sec));
CREATE TABLE bili_towers(scene INTEGER NOT NULL REFERENCES bili_scenes ON DELETE CASCADE,r INTEGER NOT NULL CHECK(r BETWEEN 1 AND 5),c INTEGER NOT NULL CHECK(c BETWEEN 1 AND 5),candidate TEXT REFERENCES forms,PRIMARY KEY(scene,r,c));
CREATE TABLE bili_foes(scene INTEGER NOT NULL REFERENCES bili_scenes ON DELETE CASCADE,r INTEGER NOT NULL CHECK(r BETWEEN 1 AND 3),c INTEGER NOT NULL CHECK(c BETWEEN 1 AND 5),candidate TEXT REFERENCES enemies,PRIMARY KEY(scene,r,c));
CREATE INDEX bili_scenes_stage ON bili_scenes(guide_stage);

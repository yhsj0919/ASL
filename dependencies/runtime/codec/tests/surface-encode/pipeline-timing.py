from pathlib import Path
import sys,statistics as st
name=sys.argv[1]
host=[]
host_file=Path(name+'.host')
for l in (host_file.read_text().splitlines() if host_file.is_file() else []):
 if 'pts=' in l: host.append({k:int(v) for k,v in (i.split('=') for i in l.split() if '=' in i)})
events={};frames=[];active=peak=0
for l in Path(name+'.trace').read_text().splitlines():
 if not l.startswith('ASL VA ns='):continue
 d=dict(i.split('=',1) for i in l.split()[2:])
 # Decoder context can detach before the final encoder callback.
 key=tuple(d[k] for k in ('pid','surface','token','gen'))
 e=d['event'];t=int(d['ns'])
 row=events.setdefault(key,{})
 row[e]=t
 if e=='encode-send':
  frames.append(row);active+=1;peak=max(active,peak)
 if e=='encode-done':active-=1
print("sent",len(frames),"peak",peak,"outstanding",active)
if not frames or active or any("encode-done" not in row for row in frames):
 raise SystemExit("incomplete encode trace")
by_pts={}
for h in host:by_pts.setdefault(h['pts'],[]).append(h)
for i,row in enumerate(frames):
 if i+1<len(frames):row["next"]=frames[i+1]["encode-send"]
 matches=[h for h in by_pts.get(i*1000000//120,[]) if row['encode-send']<=h['start']<=row['encode-done']]
 if len(matches)==1:row.update(matches[0])
for k,j in [('submit','ready'),('encode-sync','encode-begin'),('encode-send','entered'),('entered','acquired'),('acquired','start'),('encode-send','start'),('encode-send','encode-done'),('start','submitted'),('submitted','output'),('submitted','returned'),('output','done'),('returned','done'),('done','encode-done'),('encode-send','next'),('submitted','next')]:
 a=[(r[j]-r[k])/1e6 for r in frames[10:-5] if k in r and j in r]
 if a: print(k,j,len(a),round(st.median(a),3),round(sorted(a)[int(len(a)*.95)],3))

# Partition consecutive VA sends. The oldest job can complete on the
# host before FFmpeg asks for it. Do not count that overlap as IPC.
spans=[]
for i in range(10,len(frames)-5):
 cur,nxt=frames[i:i+2]
 begin,end=cur['encode-send'],nxt['encode-send']
 jobs=[r for r in frames[max(0,i-8):i+1] if begin<=r['encode-done']<=end]
 if len(jobs)!=1 or 'done' not in jobs[0]:continue
 job=jobs[0]
 reply=job['encode-done']
 sync=nxt['encode-sync']
 if not reply<=sync<=end:continue
 wait=job.get('job-wait',begin)
 if not begin<=wait<=reply:continue
 cuts=[begin,wait,max(wait,min(reply,job['done'])),reply,sync,nxt['encode-begin'],end]
 spans.append([(v-u)/1e6 for u,v in zip(cuts,cuts[1:])])
if spans:
 print('send intervals',len(spans),'mean ms')
 for label,col in zip(('send to job wait (if traced)','prior host completion','reply and guest pickup','guest including decode submissions','decode sync','prepare'),zip(*spans)):
  print(label,round(st.mean(col),3))

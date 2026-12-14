"""Re-evaluate 2–40 m tracking and paired stereo on frozen tracker dumps."""
from pathlib import Path
import json
import sys
from bench_roi import compare
from miss_audit import audit


def evaluate(root,view,seq,end):
    record=audit(root,seq,view)
    record['depth']=compare(root,seq,end,edge=True,view=view)['results']['retry']
    record['monocular']=json.loads((root/f'seq{seq}-full--{view}-score.json').read_text())
    assert record['counts']['matched']==record['depth']['center_m']['n']+record['depth']['rejected']
    return record


if __name__=='__main__':
    print(json.dumps({view:{s:evaluate(Path(sys.argv[1]),view,s,n) for s,n in [(0,100),(20,60)]}
                      for view in sys.argv[2:]},indent=2))

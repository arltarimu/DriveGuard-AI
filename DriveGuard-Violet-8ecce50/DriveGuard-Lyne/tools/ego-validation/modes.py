"""Read stderr from all.sh and summarize DG1 replay projections."""
import csv
from pathlib import Path
import sys

rows = [dict(field.split('=') for field in line.split(',')[1:])
        for line in Path(sys.argv[1]).read_text().splitlines() if line.startswith('DG1,')]
if len(rows) != 11:
    raise ValueError('Expected all eleven sequences in order')
writer = csv.writer(sys.stdout,lineterminator='\n')
writer.writerow(['sequence',*rows[0]])
for i,row in enumerate(rows):
    writer.writerow([f'{i:02}',*[int(row[key]) for key in rows[0]]])
writer.writerow(['total',*[sum(int(r[key]) for r in rows) for key in rows[0]]])

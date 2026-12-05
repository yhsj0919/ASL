import ast
from pathlib import Path
a,b=[ast.literal_eval(Path(k+".txt").read_text()) for k in ("original","rebuilt")]
a,b=dict(a),dict(b)
print("original-only",sorted(a.keys()-b.keys()),"rebuilt-only",sorted(b.keys()-a.keys()),"pixel mismatches", [p for p in a.keys()&b.keys() if a[p]!=b[p]])

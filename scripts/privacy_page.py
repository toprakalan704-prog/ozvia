# Builds site/privacy.html from PRIVACY.md so the two can't differ.
import re,html,sys
src=open('PRIVACY.md').read()
def inl(s):
    s=html.escape(s,quote=False); s=re.sub(r'`([^`]+)`',r'<code>\1</code>',s); s=re.sub(r'\*\*([^*]+)\*\*',r'<strong>\1</strong>',s); s=s.replace('https://ozvia-vert.vercel.app/privacy','<a href="/privacy">ozvia-vert.vercel.app/privacy</a>'); return s.replace("'","’")
out=[];L=src.split('\n');i=0
while i<len(L):
    l=L[i]
    if not l.strip(): i+=1;continue
    m=re.match(r'(#+) (.*)',l)
    if m: n=len(m[1]); out.append(f'<h{n}>{inl(m[2])}</h{n}>'); i+=1
    elif l.startswith('- '):
        out.append('<ul>')
        while i<len(L) and L[i].startswith('- '): out.append(f'<li>{inl(L[i][2:])}</li>'); i+=1
        out.append('</ul>')
    elif l.startswith('|'):
        rows=[]
        while i<len(L) and L[i].startswith('|'): rows.append([c.strip() for c in L[i].strip('|').split('|')]); i+=1
        out.append('<div class="scroll"><table><thead><tr>'+''.join(f'<th scope="col">{inl(c)}</th>' for c in rows[0])+'</tr></thead><tbody>')
        out+=['<tr>'+''.join(f'<td>{inl(c)}</td>' for c in r)+'</tr>' for r in rows[2:]]; out.append('</tbody></table></div>')
    else: out.append(f'<p>{inl(l)}</p>'); i+=1
body='\n'.join(out)
extra='<h2>This website</h2>\n<p>It has no cookies, analytics or scripts from other sites. Vercel hosts it and processes your IP address and request details to deliver the pages. Your language choice is kept in your browser only.</p>\n'
body=body.replace('<h2>Children</h2>',extra+'<h2>Children</h2>')
open('site/privacy.html','w').write(f'''<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Ozvia privacy policy</title>
<meta name="description" content="What Ozvia does with your traffic, what stays on your phone and what goes to servers you choose.">
<meta name="theme-color" content="#05080f">
<link rel="canonical" href="https://ozvia-vert.vercel.app/privacy">
<link rel="icon" href="/icon.svg" type="image/svg+xml">
<link rel="stylesheet" href="/site.css">
</head>
<body>
<a class="skip" href="#main">Skip to content</a>
<header class="top wrap"><a class="brand" href="/"><img src="/icon.svg" width="34" height="34" alt="">ozvia</a><a class="btn" href="/#download">Download</a></header>
<main id="main" class="band light"><div class="wrap doc">
{body}
</div></main>
<footer class="foot wrap"><span>© 2026 Ozvia</span><nav aria-label="Footer"><a href="/">Home</a></nav></footer>
</body>
</html>
''')

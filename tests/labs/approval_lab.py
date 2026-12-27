"""Exact synthetic fixture approvals; not a general approval client."""

# Resolve repository-local runtime modules for direct invocation.
import sys as _sys, pathlib as _pathlib
_REPO = _pathlib.Path(__file__).resolve().parents[2]
_sys.path.insert(0, str(_REPO))
_sys.path.insert(0, str(_REPO / "scripts"))
import concurrent.futures, http.client, json, socket, time, urllib.parse, xml.etree.ElementTree as ET
from compatibility import rpc,check

def raw(h,name,args):return rpc(h['mcpUrl'],h['token'],'tools/call',{'name':name,'arguments':args},timeout=22)

def sse(h):
    u=urllib.parse.urlsplit(h['mcpUrl']);assert u.hostname=='127.0.0.1'
    conn=http.client.HTTPConnection('127.0.0.1',u.port,timeout=12)
    conn.request('GET','/api/v1/events',headers={'Authorization':'Bearer '+h['token'],'Accept':'text/event-stream'})
    res=conn.getresponse();assert res.status==200 and res.readline()==b': connected\n' and res.readline()==b'\n'
    return conn,res

def next_prompt(response):
    while True:
        kind=None;data=[]
        while True:
            line=response.readline()
            if not line:raise RuntimeError('SSE ended before approval')
            if line in (b'\n',b'\r\n'):break
            if line.startswith(b'event: '):kind=line[7:].decode().strip()
            elif line.startswith(b'data: '):data.append(line[6:].decode().rstrip('\r\n'))
        if kind=='confirm_requested':return json.loads('\n'.join(data))

def decide(h,id,allow):
    u=urllib.parse.urlsplit(h['mcpUrl']);assert u.hostname=='127.0.0.1'
    conn=http.client.HTTPConnection('127.0.0.1',u.port,timeout=10)
    try:
        conn.request('POST','/api/v1/confirm/'+urllib.parse.quote(id,safe='')+'/decide',body=json.dumps({'allow':allow}),headers={'Authorization':'Bearer '+h['token'],'Content-Type':'application/json'})
        resp=conn.getresponse();return resp.status,json.loads(resp.read())
    finally:conn.close()

def approval_request(h,name,args,action):
    assert name in ('open_plan','import_plan_content')
    assert 'MCP fixture' in (args.get('file_path') or args.get('jmx_content',''))
    conn,response=sse(h)
    with concurrent.futures.ThreadPoolExecutor(max_workers=1) as executor:
        started=time.monotonic();future=executor.submit(raw,h,name,args)
        try:
            e=next_prompt(response);correct=e.get('toolName')==name and e.get('arguments')==args
            if not correct:decide(h,e['confirmId'],False);raise AssertionError('Unexpected confirmation; denied')
            assert e.get('expiresInSeconds')==8
            if action in ('allow','deny'):
                assert decide(h,e['confirmId'],action=='allow')==(200,{'ok':True})
            elif action=='disconnect':
                if conn.sock is not None:conn.sock.shutdown(socket.SHUT_RDWR)
                response.close();conn.close()
            elif action!='timeout':raise AssertionError(action)
            result=future.result(timeout=18);elapsed=time.monotonic()-started
            if action in ('timeout','disconnect'):
                assert elapsed<15,(action,elapsed)
                assert result['isError'] and 'declined_by_user' in result['content'][0]['text'],result
                # Late and replayed answers must not resurrect the completed request even after reconnect.
                conn2,response2=sse(h)
                try:assert decide(h,e['confirmId'],True)==(404,{'ok':False})
                finally:response2.close();conn2.close()
                print(action,'failed closed; elapsed',round(elapsed,2),'seconds; late decision rejected',flush=True)
            return result
        finally:response.close();conn.close()

def exercise_approvals(h,folder,original):
    start=check(h['mcpUrl'],h['token'],'standalone');instance=start['instanceId']
    def state():return check(h['mcpUrl'],h['token'],'standalone',instance)
    def guard(s):return {'expected_instance_id':instance,'expected_revision':s['planRevision']}
    def replacement(label):
        root=ET.parse(original).getroot();root.find('.//TestPlan').set('testname','MCP fixture '+label)
        return ET.tostring(root,encoding='unicode')
    def file_replacement(label):
        p=folder/('MCP fixture '+label+'.jmx');p.write_text(replacement(label));return str(p)
    def expect_unchanged(before):
        after=state();assert after['planRevision']==before['planRevision'] and after['planDirty']==before['planDirty'],(before,after)
    def expect_error(r,code):assert r['isError'] and code in r['content'][0]['text'],r
    assert start['externalDestructiveApprovalRequired'] and start['approvalTimeoutSeconds']==8
    # No approving subscriber initially (or an already disconnected one still being cleaned up):
    # use an actual subscriber for all controlled tests; expiry and disconnect never change tree.
    before=state();timeout_args={'file_path':file_replacement('timeout'),**guard(before)}
    approval_request(h,'open_plan',timeout_args,'timeout');expect_unchanged(before)
    before=state();disconnect_args={'jmx_content':replacement('disconnect'),**guard(before)}
    approval_request(h,'import_plan_content',disconnect_args,'disconnect');expect_unchanged(before)
    before=state();denied=approval_request(h,'import_plan_content',{'jmx_content':replacement('denied'),**guard(before)},'deny');expect_error(denied,'declined_by_user');expect_unchanged(before)
    # Approved clean plan replacement, then make unsaved edit and verify native dirty refusal.
    before=state();label='approved open';r=approval_request(h,'open_plan',{'file_path':file_replacement(label),**guard(before)},'allow');assert not r['isError'],r
    opened=state();assert not opened['planDirty'] and opened['associatedFile'] and opened['planRevision']>before['planRevision']
    tree=raw(h,'get_tree_state',{'depth':-1})['content'][0]['text'];assert 'MCP fixture '+label in tree
    stale=approval_request(h,'open_plan',{'file_path':file_replacement('stale open'),**guard(before)},'allow');expect_error(stale,'stale_revision');expect_unchanged(opened)
    edit=raw(h,'update_element_property',{'element_id':'MCP fixture '+label+'/API users','property':'ThreadGroup.num_threads','value':'1',**guard(opened)});assert not edit['isError'],edit
    dirty=state();assert dirty['planDirty']
    refused=approval_request(h,'open_plan',{'file_path':file_replacement('dirty open'),**guard(dirty)},'allow');expect_error(refused,'confirm_required');expect_unchanged(dirty)
    refused_import=approval_request(h,'import_plan_content',{'jmx_content':replacement('dirty import'),**guard(dirty)},'allow');expect_error(refused_import,'confirm_required');expect_unchanged(dirty)
    saved=folder/'approval-saved.jmx';r=raw(h,'save_plan',{'file_path':str(saved),**guard(dirty)});assert not r['isError'],r
    clean=state();assert not clean['planDirty']
    malformed=approval_request(h,'import_plan_content',{'jmx_content':'<!DOCTYPE jmeterTestPlan><jmeterTestPlan><!-- MCP fixture invalid --></jmeterTestPlan>',**guard(clean)},'allow');expect_error(malformed,'invalid_jmx');expect_unchanged(clean)
    r=approval_request(h,'import_plan_content',{'jmx_content':replacement('approved import'),**guard(clean)},'allow');assert not r['isError'],r
    imported=state();assert imported['planDirty'] and not imported['associatedFile'] and imported['planRevision']>clean['planRevision']
    tree=raw(h,'get_tree_state',{'depth':-1})['content'][0]['text'];assert 'MCP fixture approved import' in tree
    stale=approval_request(h,'import_plan_content',{'jmx_content':replacement('stale import'),**guard(clean)},'allow');expect_error(stale,'stale_revision');expect_unchanged(imported)
    final=folder/'imported-save.jmx';r=raw(h,'save_plan',{'file_path':str(final),**guard(imported)});assert not r['isError'] and final.exists(),r
    assert ET.parse(final).getroot().find('.//TestPlan').get('testname')=='MCP fixture approved import'
    print('guarded open/import: exact approvals, stale rejects, dirty refusal, forbidden DOCTYPE rejected, native save verified; user denial preserved',flush=True)

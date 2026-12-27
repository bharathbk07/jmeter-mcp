"""Local fixture-only integration tests for actual MCP tree tools and IDE confirmation events.
This is not an approval client for real user plans. It never approves unexpected events.
"""

# Resolve repository-local runtime modules for direct invocation.
import sys as _sys, pathlib as _pathlib
_REPO = _pathlib.Path(__file__).resolve().parents[2]
_sys.path.insert(0, str(_REPO))
_sys.path.insert(0, str(_REPO / "scripts"))
import concurrent.futures, http.client, json, urllib.parse, xml.etree.ElementTree as ET
from compatibility import rpc, check

def raw(h, name, args):
    return rpc(h['mcpUrl'],h['token'],'tools/call',{'name':name,'arguments':args},timeout=35 if name=='get_test_results' else 15)

def confirmed_fixture(h,name,args,allow):
    assert name in ('move_element','delete_element')
    assert 'MCP fixture' in args['element_id']
    u=urllib.parse.urlsplit(h['mcpUrl']);assert u.hostname=='127.0.0.1'
    headers={'Authorization':'Bearer '+h['token']}
    stream=http.client.HTTPConnection('127.0.0.1',u.port,timeout=12)
    stream.request('GET','/api/v1/events',headers={**headers,'Accept':'text/event-stream'})
    response=stream.getresponse();assert response.status==200
    assert response.readline()==b': connected\n';assert response.readline()==b'\n'
    with concurrent.futures.ThreadPoolExecutor(max_workers=1) as executor:
        future=executor.submit(raw,h,name,args)
        try:
            # Read one complete SSE frame at a time; skip unrelated plan events/heartbeats.
            while True:
                kind=None; data=[]
                while True:
                    line=response.readline()
                    if not line:raise RuntimeError('SSE disconnected before confirmation')
                    if line in (b'\n',b'\r\n'):break
                    if line.startswith(b'event: '):kind=line[7:].decode().strip()
                    elif line.startswith(b'data: '):data.append(line[6:].decode().rstrip('\r\n'))
                if kind!='confirm_requested':continue
                event=json.loads('\n'.join(data));break
            match=event.get('toolName')==name and event.get('arguments')==args
            decision=http.client.HTTPConnection('127.0.0.1',u.port,timeout=10)
            decision.request('POST','/api/v1/confirm/'+urllib.parse.quote(event['confirmId'],safe='')+'/decide',body=json.dumps({'allow':bool(allow and match)}),headers={**headers,'Content-Type':'application/json'})
            resp=decision.getresponse();assert resp.status==200 and json.loads(resp.read())['ok'];decision.close()
            assert match,'Confirmation event did not match the exact local fixture request; denied'
            return future.result(timeout=12)
        finally:response.close();stream.close()

def exercise_tree(h,folder):
    info=check(h['mcpUrl'],h['token'],'standalone');instance=info['instanceId']
    def state():return check(h['mcpUrl'],h['token'],'standalone',instance)
    def guard(info):return {'expected_instance_id':instance,'expected_revision':info['planRevision']}
    exercised=set()
    def edit(name,arguments,confirmation=False):
        before=state();args={**arguments,**guard(before)}
        missing=raw(h,name,arguments);assert missing['isError'] and 'expected_' in missing['content'][0]['text'],(name,missing)
        result=confirmed_fixture(h,name,args,True) if confirmation else raw(h,name,args)
        assert not result['isError'],(name,result)
        after=state();assert after['planRevision']>before['planRevision'] and (after['planDirty'] or name=='save_plan'),(name,before['planRevision'],after['planRevision'])
        # Verify the old revision fails without changing live plan state.
        stale=confirmed_fixture(h,name,args,True) if confirmation else raw(h,name,args)
        assert stale['isError'] and 'stale_revision' in stale['content'][0]['text'],(name,stale)
        assert state()['planRevision']==after['planRevision'],name
        exercised.add(name)
        return result['content'][0]['text']
    group='Advanced API order lifecycle/API users';a=group+'/MCP fixture A';b=group+'/MCP fixture B'
    login=group+'/TXN_01_Authenticate/API_01_Login'
    for label in ('MCP fixture A','MCP fixture B'):
        edit('add_element',{'element_type':'GenericController','parent_id':group,'name':label})
    edit('toggle_element',{'element_id':a,'enabled':False})
    edit('rename_element',{'element_id':a,'new_name':'MCP fixture Renamed A'});a=group+'/MCP fixture Renamed A'
    edit('add_element',{'element_type':'ConstantTimer','parent_id':a,'name':'MCP fixture Timer','config':{'ConstantTimer.delay':'1'}})
    result=edit('duplicate_element',{'element_id':a+'/MCP fixture Timer'});assert 'MCP fixture Timer[2]' in result,result
    edit('rename_element',{'element_id':a+'/MCP fixture Timer[2]','new_name':'MCP fixture Clone'})
    edit('reorder_element',{'element_id':a+'/MCP fixture Clone','new_index':0})
    tree=raw(h,'get_tree_state',{'depth':-1})['content'][0]['text'];assert tree.index('MCP fixture Clone')<tree.index('MCP fixture Timer'),tree
    # A different destructive request is denied and never retried; verify original remains.
    before=state();denied=confirmed_fixture(h,'delete_element',{'element_id':a+'/MCP fixture Timer',**guard(before)},False)
    assert denied['isError'] and 'declined_by_user' in denied['content'][0]['text'],denied
    assert state()['planRevision']==before['planRevision']
    # Explicit approval for a distinct fixture node; stale repeats rejected before mutation.
    edit('move_element',{'element_id':a+'/MCP fixture Clone','new_parent_id':b},True)
    edit('delete_element',{'element_id':b+'/MCP fixture Clone'},True)
    # Exercise both list types on the original Login request, and retain native evidence.
    edit('set_property_list',{'element_id':login+'/HTTP status','property':'Asserion.test_strings','values':['200','201']})
    edit('set_structured_property_list',{'element_id':login+'/Request headers','property':'HeaderManager.headers','entries':[{'name':'Content-Type','value':'application/json'},{'name':'X-MCP-Fixture','value':'synthetic'}]})
    saved=folder/'tree-edited.jmx';edit('save_plan',{'file_path':str(saved)})
    root=ET.parse(saved).getroot()
    nodes=lambda label:[e for e in root.iter() if e.get('testname')==label]
    assert len(nodes('MCP fixture Renamed A'))==1 and nodes('MCP fixture Renamed A')[0].get('enabled')=='false'
    assert len(nodes('MCP fixture B'))==1 and len(nodes('MCP fixture Timer'))==1 and not nodes('MCP fixture Clone')
    timers=nodes('MCP fixture Timer');assert any(e.get('name')=='ConstantTimer.delay' and e.text=='1' for e in timers[0].iter())
    assert any([e.text for e in p if e.tag=='stringProp']==['200','201'] for p in root.iter('collectionProp') if p.get('name')=='Asserion.test_strings')
    assert any(e.text=='X-MCP-Fixture' for e in root.iter('stringProp') if e.get('name')=='Header.name')
    # Restore the login assertion so subsequent native replay remains valid.
    edit('set_property_list',{'element_id':login+'/HTTP status','property':'Asserion.test_strings','values':['200']})
    final=folder/'tree-validated.jmx';edit('save_plan',{'file_path':str(final)})
    outcome=raw(h,'get_test_results',{'timeout_seconds':25})['content'][0]['text'];assert 'Total samples: 8, passed: 8, failed: 0' in outcome,outcome
    assert exercised=={'add_element','toggle_element','rename_element','duplicate_element','reorder_element','move_element','delete_element','set_property_list','set_structured_property_list','save_plan'},exercised
    print('tree tools: 10 native editing/save operations verified; missing/stale revisions rejected, native approval for move/delete and distinct denied deletion preserved, edited plan replay 8/8',flush=True)
    return final

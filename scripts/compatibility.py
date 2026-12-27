"""Read-only compatibility handshake for the JMeter MCP foundation.
Never executes, edits, or starts a plan. Rejects unknown runtime combinations.
"""
import argparse, hashlib, json, os, pathlib, re, stat, urllib.request, urllib.parse
from uuid import uuid4

class CompatibilityError(RuntimeError): pass
class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise CompatibilityError('MCP redirects are not accepted')

REQUIRED = {'get_runtime_info','get_tree_state','get_element_config','get_element_schema'}

def validate_url(url):
    u=urllib.parse.urlsplit(url)
    if u.scheme!='http' or u.hostname!='127.0.0.1' or u.username or u.password or not u.port or u.path!='/mcp' or u.query or u.fragment:
        raise CompatibilityError('Select an explicit IPv4 loopback /mcp endpoint')
    return url

def rpc(url, token, method, params=None, notification=False, timeout=15):
    msg={'jsonrpc':'2.0','method':method}
    if not notification:msg['id']=str(uuid4())
    if params is not None:msg['params']=params
    req=urllib.request.Request(validate_url(url),json.dumps(msg).encode(),{'Authorization':'Bearer '+token,'Accept':'application/json, text/event-stream','Content-Type':'application/json'})
    # No environment proxy and no redirects: credentials stay on selected endpoint.
    opener=urllib.request.build_opener(urllib.request.ProxyHandler({}),NoRedirect())
    with opener.open(req,timeout=timeout) as response:
        raw=response.read(2_000_001)
        if len(raw)>2_000_000:raise CompatibilityError('Compatibility response exceeds bound')
    if notification:return None
    data=json.loads(raw)
    if data.get('id')!=msg['id'] or data.get('jsonrpc')!='2.0' or 'error' in data:raise CompatibilityError('Unexpected JSON-RPC response')
    return data['result']

def validate_info(info, discovered, expected_mode, expected_instance=None, expected_inventory=None):
    required=REQUIRED
    if info.get('bridgeVersion') not in {'0.6.0','0.7.0','0.8.0','0.9.0','0.10.0','0.11.0','0.12.0','0.13.0','0.14.0','0.14.1','0.15.0','0.16.0'}:raise CompatibilityError('Unsupported bridge protocol')
    if info.get('pluginVersion')!='4.1.1':raise CompatibilityError('Unverified backend release')
    if info.get('jmeterVersion')!='5.6.3':raise CompatibilityError('JMeter version has not passed compatibility qualification')
    if info.get('javaFeature')!=21:raise CompatibilityError('Java version has not passed compatibility qualification')
    if info.get('ownerMode')!=expected_mode:raise CompatibilityError('Wrong JMeter endpoint mode')
    instance=info.get('instanceId')
    if not instance or (expected_instance and instance!=expected_instance):raise CompatibilityError('JMeter endpoint changed; reselect explicitly')
    advertised=set(info.get('tools',[]))
    if advertised!=discovered or not required<=discovered:raise CompatibilityError('Capability mismatch')
    if not info.get('pluginInventoryAvailable') or info.get('pluginInventoryScope')!='installed-lib-ext-only':raise CompatibilityError('Installed extension inventory unavailable')
    entries=info.get('installedExtensions',[])
    if len(entries)>512 or len({e['name'] for e in entries})!=len(entries):raise CompatibilityError('Invalid extension inventory')
    digest=hashlib.sha256()
    for e in entries:
        if not re.fullmatch(r'[0-9a-f]{64}',e['sha256']):raise CompatibilityError('Invalid extension hash')
        digest.update((e['name']+'\0'+e['sha256']+'\n').encode('utf-8'))
    inventory=digest.hexdigest()
    if inventory!=info.get('pluginInventorySha256') or (expected_inventory and inventory!=expected_inventory):raise CompatibilityError('Installed extension inventory mismatch')
    if expected_mode=='standalone' and (not info.get('planRevisionAvailable') or not isinstance(info.get('planRevision'), int) or not isinstance(info.get('planDirty'),bool)):
        raise CompatibilityError('Standalone plan state unavailable')
    if expected_mode=='standalone' and set(info.get('revisionGuardedTools',[]))!={'update_element_property','save_plan','add_element','set_property_list','set_structured_property_list','delete_element','toggle_element','move_element','duplicate_element','rename_element','reorder_element','open_plan','import_plan_content','apply_correlation','parameterize_values'}:
        raise CompatibilityError('Standalone guarded-edit capability missing')
    if expected_mode=='standalone' and (info.get('externalDestructiveApprovalRequired') is not True or not isinstance(info.get('approvalTimeoutSeconds'),int) or not 2<=info['approvalTimeoutSeconds']<=120):
        raise CompatibilityError('Standalone bounded approval capability missing')
    if expected_mode=='standalone' and (info.get('correlationScanIdRequired') is not True or info.get('parameterizationPreviewNeedsRevision') is not False):
        raise CompatibilityError('Standalone correlation/parameterization capability missing')
    if expected_mode=="embedded-gui" and info.get("bridgeVersion") in {"0.7.0","0.8.0","0.9.0","0.10.0","0.11.0","0.12.0","0.13.0","0.14.0","0.14.1","0.15.0","0.16.0"} and (not info.get("planRevisionAvailable") or not isinstance(info.get("planRevision"),int) or info.get("revisionScope")!="native_gui_serialized_tree_and_dirty_state"):
        raise CompatibilityError("GUI revision state unavailable")
    return info

def check(url, token, expected_mode, expected_instance=None, expected_inventory=None):
    init=rpc(url,token,'initialize',{'protocolVersion':'2025-03-26','clientInfo':{'name':'jmeter-mcp-compatibility','version':'0.16.0'},'capabilities':{}})
    if init.get('protocolVersion')!='2025-03-26' or init.get('serverInfo',{}).get('name')!='feather-wand':raise CompatibilityError('Unexpected MCP backend/protocol')
    rpc(url,token,'notifications/initialized',notification=True)
    listado=rpc(url,token,'tools/list')
    discovered={x['name'] for x in listado['tools']}
    if not REQUIRED<=discovered:raise CompatibilityError('Required runtime discovery tool(s) missing')
    result=rpc(url,token,'tools/call',{'name':'get_runtime_info','arguments':{}})
    if result.get('isError'):raise CompatibilityError('Runtime discovery failed')
    info=json.loads(result['content'][0]['text'])
    return validate_info(info,discovered,expected_mode,expected_instance,expected_inventory)

if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--url',required=True)
    parser.add_argument('--token-file',type=pathlib.Path,required=True)
    parser.add_argument('--mode',choices=['standalone','embedded-gui'],required=True)
    parser.add_argument('--expect-instance')
    parser.add_argument('--expect-inventory')
    args=parser.parse_args()
    try:
        meta=args.token_file.stat()
        if not stat.S_ISREG(meta.st_mode) or meta.st_uid!=os.getuid() or meta.st_mode & 0o077:raise CompatibilityError('Token file must be owner-only')
        print(json.dumps(check(args.url,args.token_file.read_text().strip(),args.mode,args.expect_instance,args.expect_inventory),indent=2))
    except (CompatibilityError,OSError,ValueError,KeyError,TypeError) as e:
        parser.exit(1,'Compatibility check failed: '+str(e)+'\n')

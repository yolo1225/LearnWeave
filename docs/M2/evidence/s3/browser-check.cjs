async (page) => {
  await page.setViewportSize({width:1440,height:900});
  const id = '11111111-1111-4111-8111-111111111111';
  const hit = {sourceId:id,sourceVersionId:id,parsingRevisionId:id,buildId:id,chunkId:'c'.repeat(64),parentId:'d'.repeat(64),title:'JOIN 合成资料',snippet:'JOIN😀',text:'前文JOIN😀后文',exactMatchLocator:{kind:'textRange',startCodePoint:2,endCodePoint:7},contextLocator:{kind:'textRange',startCodePoint:0,endCodePoint:9},contextTruncated:false,isCurrent:true};
  let revoked=false;
  await page.route('**/api/v1/**',async route=>{
    const path=new URL(route.request().url()).pathname;
    let data={},status=200;
    if(path.endsWith('/auth/me'))data={userId:id,username:'synthetic',displayName:'测试学习者',role:'user',status:'active',learnerId:id};
    else if(path.endsWith('/auth/csrf'))data={csrfToken:'synthetic'};
    else if(path==='/api/v1/collections')data=[{collectionId:id,name:'S3 合成资料集合',visibility:'private',createdAt:'2026-11-29T00:00:00Z'}];
    else if(path.endsWith('/search'))data={results:[hit],notIndexedCount:0,scopeDigest:'test'};
    else if(path.includes('/chunks/')){if(revoked)status=404;else data=hit;}
    else if(path.endsWith('/sources'))data={items:[],nextCursor:null};
    else data={collectionId:id,name:'S3 合成资料集合',state:'active',version:1,sourceCount:0,createdAt:'2026-11-29T00:00:00Z',updatedAt:'2026-11-29T00:00:00Z'};
    await route.fulfill({status,contentType:'application/json',body:JSON.stringify({data:status===200?data:null,error:status===200?null:{code:'CONTENT_NOT_FOUND',message:'资料已移除，无法查看原文'}})});
  });
  await page.goto('http://127.0.0.1:5173/');
  await page.getByRole('button',{name:'资料库',exact:true}).click();
  await page.getByRole('button',{name:'打开集合 →',exact:true}).click();
  await page.getByLabel('搜索问题或关键词').fill('LEFT JOIN');
  await page.getByRole('button',{name:'搜索资料',exact:true}).click();
  const open=page.getByRole('button',{name:'JOIN 合成资料 · 查看原文'});
  await open.click();await page.locator('mark').waitFor();
  if(await page.locator('mark').textContent()!=='JOIN😀')throw new Error('码点高亮错误');
  await page.screenshot({path:'../tmp/s3-search-desktop.png',fullPage:true});
  await page.getByRole('button',{name:'关闭原文',exact:true}).click();revoked=true;await open.click();
  await page.getByRole('alert').filter({hasText:'资料已移除'}).waitFor();
  if(await page.locator('mark').count())throw new Error('撤销后残留正文');
  await page.setViewportSize({width:390,height:844});
  await page.screenshot({path:'../tmp/s3-search-mobile.png',fullPage:true});
  if(await page.evaluate(()=>document.documentElement.scrollWidth>window.innerWidth))throw new Error('页面横向溢出');
  return 'PASS: 搜索、原文重新授权、emoji高亮、撤销提示、390px布局（HTTP替身）';
}


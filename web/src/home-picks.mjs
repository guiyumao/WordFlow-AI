const starters = ['walk the dog','wind the usb cable','strong wind','take the bus','borrow a book','look up a word'];
/** Editorial starter list, not AI personalization. Only return valid unique targets. */
export function homePicks(items, take=3){
  const index = new Map(items.map(item=>[item.content.phrase.toLowerCase(),item]));
  const seen = new Set();
  const out = [];
  if(take<=0)return out;
  for(const item of [...starters.map(key=>index.get(key)).filter(Boolean),...items]){
    const key = item.content.target.trim().toLowerCase();
    if(!key||seen.has(key))continue;
    seen.add(key);out.push(item);
    if(out.length>=take)break;
  }
  return out;
}

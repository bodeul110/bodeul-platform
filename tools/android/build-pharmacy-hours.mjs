// 서울 열린데이터광장 OA-20402 JSON에서 일정 대조에 필요한 공개 열만 남긴다.
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs';
import { gzipSync } from 'node:zlib';

const input = process.argv[2];
if (!input) throw Error('서울시 약국 운영시간 정보 JSON 경로가 필요합니다.');
const { DATA } = JSON.parse(readFileSync(input, 'utf8').replace(/^\uFEFF/, ''));
const latest = Math.max(...DATA.map(row => Number(row.work_dttm)));
const hhmm = value => /^(?:[01]\d|2[0-3])[0-5]\d$|^2400$/.test(value);
const rows = [];
for (const item of DATA) {
  if (!Number.isSafeInteger(item.work_dttm) || latest - item.work_dttm > 86400000) continue;
  const { dutyname: name, wgs84lat: lat, wgs84lon: lon } = item;
  if (!name || /[\t\r\n]/.test(name) || !(lat > 37 && lat < 38 && lon > 126 && lon < 128)) continue;
  const times = Array.from({length: 8}, (_, i) => {
    const start = item['dutytime' + (i + 1) + 's'];
    const end = item['dutytime' + (i + 1) + 'c'];
    return hhmm(start) && hhmm(end) && start !== '2400' && start !== end ? start + end : '-';
  });
  if (times.every(t => t === '-')) continue;
  rows.push([name.trim(), Number(lat).toFixed(5), Number(lon).toFixed(5), ...times].join('\t'));
}
if (!(rows.length >= 1000) || !Number.isSafeInteger(latest)) throw Error('파일의 형식과 기준일을 확인하세요.');
const target = new URL('../../app/src/debug/assets/', import.meta.url);
mkdirSync(target, {recursive: true});
writeFileSync(new URL('seoul-pharmacy.tsv.gz', target), gzipSync([latest, ...rows.sort()].join('\n'), {level: 9}));
console.log('약국 운영 일정:', rows.length, '기준일:', new Date(latest).toISOString().slice(0, 10));

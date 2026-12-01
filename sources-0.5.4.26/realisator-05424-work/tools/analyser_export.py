"""Analyse un CSV créé par Realisator 0.5.4.4, sans modules supplémentaires.
Usage : py tools\analyser_export.py "...\replay_videos\realisator_last_export_timing.csv"
"""
import csv
import math
import statistics
import sys
from pathlib import Path


def main(file):
    path = Path(file)
    with path.open('r', encoding='utf-8', newline='') as source:
        rows = list(csv.DictReader(source))
    if len(rows) < 2:
        print('Il faut au moins 2 images dans le CSV.')
        return 1
    dt, moving, duplicated_moving = [], 0, 0
    pos_delta = []
    counts = {'captures_identiques': 0, 'pas_de_mouvement': 0, 'rotations_seules': 0}
    previous = rows[0]
    for current in rows[1:]:
        try:
            t = (int(current['video_time_us']) - int(previous['video_time_us'])) / 1000
            dt.append(t)
            dx = float(current['camera_x']) - float(previous['camera_x'])
            dy = float(current['camera_y']) - float(previous['camera_y'])
            dz = float(current['camera_z']) - float(previous['camera_z'])
            distance = math.sqrt(dx * dx + dy * dy + dz * dz)
            pos_delta.append(distance)
            angular = abs(float(current['yaw']) - float(previous['yaw'])) + abs(float(current['pitch']) - float(previous['pitch']))
            motion = distance > 1e-5 or angular > 1e-4
            duplicate = current['gpu_signature'] == previous['gpu_signature']
            if duplicate:
                counts['captures_identiques'] += 1
            if motion:
                moving += 1
                duplicated_moving += int(duplicate)
                if distance <= 1e-5: counts['rotations_seules'] += 1
            else:
                counts['pas_de_mouvement'] += 1
        except (ValueError, KeyError) as exc:
            print('CSV incompatible :', exc)
            return 1
        previous = current
    print(f'Images capturées : {len(rows)}')
    print(f'Intervalle vidéo moyen : {statistics.mean(dt):.6f} ms (min {min(dt):.6f}; max {max(dt):.6f})')
    print(f'Images avec mouvement de caméra : {moving}/{len(rows)-1}')
    print(f'Captures GPU identiques sur ces images : {duplicated_moving}/{moving}')
    print(f'Captures identiques au total : {counts["captures_identiques"]}/{len(rows)-1}')
    print(f'Images avec caméra immobile : {counts["pas_de_mouvement"]}')
    print(f'Images avec rotation seule : {counts["rotations_seules"]}')
    if moving >= 10 and duplicated_moving * 5 > moving:
        print('ATTENTION : plus de 20 % des images montrent un changement de caméra sans changement de la signature GPU.')
        print('Un problème de capture/rendu ou un paysage uniforme est possible. Fournir ce CSV et un extrait vidéo.')
    elif moving >= 10:
        print('Les signatures évoluent pendant les mouvements de caméra. Si la vidéo saccade, examiner les entités/replay ou le lecteur vidéo.')
    else:
        print('Le mouvement de caméra est trop faible pour conclure sur les images répétées.')
    return 0


if __name__ == '__main__':
    if len(sys.argv) != 2:
        print('Usage: py tools\\analyser_export.py CHEMIN_DU_CSV')
        sys.exit(2)
    sys.exit(main(sys.argv[1]))

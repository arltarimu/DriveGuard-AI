import cv2
from PIL import Image

source = r"checks\challenge-lane-overlay.mp4"
output = r"checks\challenge-lane-overlay.gif"
cap = cv2.VideoCapture(source)
frames = []
index = 0
while True:
    ok, frame = cap.read()
    if not ok:
        break
    if index % 12 == 0:
        rgb = cv2.cvtColor(frame, cv2.COLOR_BGR2RGB)
        frames.append(Image.fromarray(rgb))
    index += 1
cap.release()
frames[0].save(output, save_all=True, append_images=frames[1:], duration=400, loop=0, optimize=True)
print(len(frames), "frames", output)

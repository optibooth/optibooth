// The shutter on the tablet: countdown, flash, and a finished collage drops onto the page.
// Without JavaScript the picture simply stays as it is.
const booth = document.querySelector(".booth");
const shutter = booth.querySelector(".shutter");
const hint = booth.querySelector(".hint");
const count = booth.querySelector(".count");
const flash = booth.querySelector(".flash");
const status = booth.querySelector("[role=status]");
const calm = matchMedia("(prefers-reduced-motion: reduce)");
const wait = (ms) => new Promise((done) => setTimeout(done, ms));

let prints = [];
let shot = 0;

shutter.hidden = hint.hidden = false;
flash.addEventListener("animationend", () => flash.classList.remove("on"));

shutter.addEventListener("click", async () => {
  shutter.disabled = true;
  hint.hidden = true;
  // Loaded only now: visitors who never press the shutter do not pay for the pictures.
  if (!prints.length) prints = [...document.importNode(booth.querySelector("template").content, true).children];
  const slot = shot % prints.length;
  const print = prints[slot];
  const ready = print.decode().catch(() => {});

  for (const n of [3, 2, 1]) {
    count.textContent = n;
    await wait(650);
  }
  count.textContent = "";
  await ready;
  if (!calm.matches) flash.classList.add("on");

  // Appending again puts the picture on top and restarts its animation.
  print.className = `print new s${slot}`;
  booth.append(print);
  status.textContent = `${booth.dataset.done} ${print.alt}`;
  shot++;
  shutter.disabled = false;
  shutter.focus({ preventScroll: true });
});

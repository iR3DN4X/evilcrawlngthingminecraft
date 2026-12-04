// Minecraft's Vec3 (net.minecraft.world.phys.Vec3) for the port: immutable, same method names, so the
// Java reads across line by line. Plain {x, y, z} objects from the Script API go in through Vec3.of().

export class Vec3 {
  constructor(x = 0, y = 0, z = 0) {
    this.x = x;
    this.y = y;
    this.z = z;
  }

  static of(v) {
    return v instanceof Vec3 ? v : new Vec3(v.x, v.y, v.z);
  }

  add(x, y, z) {
    if (typeof x === "object") return new Vec3(this.x + x.x, this.y + x.y, this.z + x.z);
    return new Vec3(this.x + x, this.y + y, this.z + z);
  }

  subtract(x, y, z) {
    if (typeof x === "object") return new Vec3(this.x - x.x, this.y - x.y, this.z - x.z);
    return new Vec3(this.x - x, this.y - y, this.z - z);
  }

  scale(k) {
    return new Vec3(this.x * k, this.y * k, this.z * k);
  }

  multiply(x, y, z) {
    if (typeof x === "object") return new Vec3(this.x * x.x, this.y * x.y, this.z * x.z);
    return new Vec3(this.x * x, this.y * y, this.z * z);
  }

  dot(v) {
    return this.x * v.x + this.y * v.y + this.z * v.z;
  }

  cross(v) {
    return new Vec3(this.y * v.z - this.z * v.y, this.z * v.x - this.x * v.z, this.x * v.y - this.y * v.x);
  }

  lengthSqr() {
    return this.x * this.x + this.y * this.y + this.z * this.z;
  }

  length() {
    return Math.sqrt(this.lengthSqr());
  }

  horizontalDistance() {
    return Math.sqrt(this.x * this.x + this.z * this.z);
  }

  distanceToSqr(v) {
    const dx = this.x - v.x, dy = this.y - v.y, dz = this.z - v.z;
    return dx * dx + dy * dy + dz * dz;
  }

  distanceTo(v) {
    return Math.sqrt(this.distanceToSqr(v));
  }

  /** Minecraft's normalize(): a vector shorter than 1e-4 becomes ZERO. */
  normalize() {
    const l = this.length();
    return l < 1e-4 ? Vec3.ZERO : new Vec3(this.x / l, this.y / l, this.z / l);
  }

  equals(v) {
    return !!v && this.x === v.x && this.y === v.y && this.z === v.z;
  }

  /** For the Script API. */
  plain() {
    return { x: this.x, y: this.y, z: this.z };
  }

  toString() {
    return `(${this.x.toFixed(2)}, ${this.y.toFixed(2)}, ${this.z.toFixed(2)})`;
  }

  /** Vec3.directionFromRotation(pitch, yaw), in degrees, Minecraft's convention. */
  static directionFromRotation(pitch, yaw) {
    const f = Math.cos(-yaw * (Math.PI / 180) - Math.PI);
    const g = Math.sin(-yaw * (Math.PI / 180) - Math.PI);
    const h = -Math.cos(-pitch * (Math.PI / 180));
    const i = Math.sin(-pitch * (Math.PI / 180));
    return new Vec3(g * h, i, f * h);
  }
}

Vec3.ZERO = new Vec3(0, 0, 0);

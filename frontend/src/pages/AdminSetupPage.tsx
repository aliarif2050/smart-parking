import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import {
  AlertCircle,
  CheckCircle2,
  Plus,
  RefreshCw,
  Settings,
  ShieldAlert,
  Trash2,
} from 'lucide-react';
import { adminCrudApi, ApiError } from '../api/client';
import { SlotStatusBadge } from '../components/SlotStatusBadge';
import { useApp } from '../context/AppContext';
import type {
  AdminFlaggedPlateDto,
  AdminLotDto,
  AdminSectionDto,
  AdminSlotDto,
  AdminTariffDto,
  AdminUserDto,
  PlateFormat,
  Role,
  TariffType,
} from '../types/api';
import { formatKarachiDateTime, formatPaisa } from '../utils/format';

type SetupTab = 'lots' | 'slots' | 'tariffs' | 'users' | 'flagged';

export function AdminSetupPage() {
  const { user, selectedLotId, refreshLots } = useApp();
  const [tab, setTab] = useState<SetupTab>('lots');

  const [lots, setLots] = useState<AdminLotDto[]>([]);
  const [sections, setSections] = useState<AdminSectionDto[]>([]);
  const [slots, setSlots] = useState<AdminSlotDto[]>([]);
  const [tariffs, setTariffs] = useState<AdminTariffDto[]>([]);
  const [users, setUsers] = useState<AdminUserDto[]>([]);
  const [flaggedPlates, setFlaggedPlates] = useState<AdminFlaggedPlateDto[]>([]);

  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [notice, setNotice] = useState<string | null>(null);

  // Lots form
  const [lotName, setLotName] = useState('');
  const [lotAddress, setLotAddress] = useState('');
  const [lotLat, setLotLat] = useState('33.6844');
  const [lotLng, setLotLng] = useState('73.0479');
  const [lotPlateFormat, setLotPlateFormat] = useState<PlateFormat>('PAKISTAN');

  // Section & Slot form
  const [sectionCode, setSectionCode] = useState('');
  const [slotSectionId, setSlotSectionId] = useState<string>('');
  const [slotNumber, setSlotNumber] = useState('11');
  const [slotRank, setSlotRank] = useState('41');

  // Tariff form
  const [tariffType, setTariffType] = useState<TariffType>('HOURLY');
  const [ratePaisa, setRatePaisa] = useState('5000');
  const [peakRatePaisa, setPeakRatePaisa] = useState('8000');
  const [peakStart, setPeakStart] = useState('17:00:00');
  const [peakEnd, setPeakEnd] = useState('21:00:00');
  const [graceMinutes, setGraceMinutes] = useState('10');

  // User form
  const [userFullName, setUserFullName] = useState('');
  const [userEmail, setUserEmail] = useState('');
  const [userPassword, setUserPassword] = useState('');
  const [userRole, setUserRole] = useState<Role>('GUARD');

  // Flagged plate form
  const [flagPlate, setFlagPlate] = useState('');
  const [flagReason, setFlagReason] = useState('');
  const [confirmDeleteFlagId, setConfirmDeleteFlagId] = useState<number | null>(null);

  const loadAll = useCallback(async () => {
    if (!user || user.role !== 'ADMIN') return;
    setLoading(true);
    setError(null);
    try {
      const [lotsRes, secRes, slotRes, tarRes, usrRes, flagRes] = await Promise.all([
        adminCrudApi.listLots(),
        adminCrudApi.listSections(selectedLotId),
        adminCrudApi.listSlots(selectedLotId),
        adminCrudApi.listTariffs(selectedLotId),
        adminCrudApi.listUsers(),
        adminCrudApi.listFlaggedPlates(),
      ]);
      setLots(lotsRes);
      setSections(secRes);
      setSlots(slotRes);
      setTariffs(tarRes);
      setUsers(usrRes);
      setFlaggedPlates(flagRes);
      if (secRes.length > 0) {
        setSlotSectionId((prev) =>
          secRes.some((s) => String(s.id) === prev) ? prev : String(secRes[0].id)
        );
      }
    } catch (err) {
      setError(err instanceof ApiError ? err.detail : 'Unable to load admin setup data');
    } finally {
      setLoading(false);
    }
  }, [selectedLotId, user]);

  useEffect(() => {
    void loadAll();
  }, [loadAll]);

  if (!user || user.role !== 'ADMIN') {
    return (
      <div className="card stack-2" style={{ maxWidth: '560px', margin: '24px auto' }}>
        <div className="row-wrap">
          <ShieldAlert size={24} color="#991b1b" aria-hidden="true" />
          <h1 className="card-title">Admin Role Required</h1>
        </div>
        <p style={{ margin: 0 }}>
          Lot, slot, tariff, user, and flagged-plate setup requires an{' '}
          <strong>ADMIN</strong> account.
        </p>
        <div className="row-wrap">
          <Link to="/login" className="btn btn-primary">
            Sign In as Admin
          </Link>
          <Link to="/" className="btn btn-secondary">
            Lots Overview
          </Link>
        </div>
      </div>
    );
  }

  const handleApiError = (err: unknown, fallback: string) => {
    if (err instanceof ApiError) {
      setError(err.detail);
      setFieldErrors(err.errors);
    } else {
      setError(fallback);
    }
  };

  const handleCreateLot = async (e: FormEvent) => {
    e.preventDefault();
    setError(null);
    setFieldErrors({});
    setNotice(null);
    try {
      await adminCrudApi.createLot({
        name: lotName.trim(),
        address: lotAddress.trim(),
        latitude: Number(lotLat),
        longitude: Number(lotLng),
        plateFormat: lotPlateFormat,
        active: true,
      });
      setLotName('');
      setLotAddress('');
      setNotice('Parking lot created.');
      await Promise.all([loadAll(), refreshLots()]);
    } catch (err) {
      handleApiError(err, 'Failed to create lot');
    }
  };

  const handleToggleLotActive = async (lot: AdminLotDto) => {
    setError(null);
    setNotice(null);
    try {
      await adminCrudApi.updateLot(lot.id, { ...lot, active: !lot.active });
      setNotice(`Lot ${lot.name} updated.`);
      await Promise.all([loadAll(), refreshLots()]);
    } catch (err) {
      handleApiError(err, 'Failed to update lot');
    }
  };

  const handleCreateSection = async (e: FormEvent) => {
    e.preventDefault();
    setError(null);
    setFieldErrors({});
    setNotice(null);
    try {
      await adminCrudApi.createSection({
        lotId: selectedLotId,
        code: sectionCode.trim(),
      });
      setSectionCode('');
      setNotice('Section added.');
      await loadAll();
    } catch (err) {
      handleApiError(err, 'Failed to create section');
    }
  };

  const handleCreateSlot = async (e: FormEvent) => {
    e.preventDefault();
    setError(null);
    setFieldErrors({});
    setNotice(null);
    try {
      await adminCrudApi.createSlot({
        sectionId: Number(slotSectionId),
        number: Number(slotNumber),
        distanceRank: Number(slotRank),
        status: 'FREE',
      });
      setNotice('Slot created.');
      await Promise.all([loadAll(), refreshLots()]);
    } catch (err) {
      handleApiError(err, 'Failed to create slot');
    }
  };

  const handleToggleSlotClosed = async (slot: AdminSlotDto) => {
    setError(null);
    setNotice(null);
    const nextStatus = slot.status === 'OUT_OF_SERVICE' ? 'FREE' : 'OUT_OF_SERVICE';
    try {
      await adminCrudApi.patchSlot(slot.id, { status: nextStatus });
      setNotice(`Slot #${slot.id} set to ${nextStatus}.`);
      await Promise.all([loadAll(), refreshLots()]);
    } catch (err) {
      handleApiError(err, 'Failed to update slot status');
    }
  };

  const handleCreateTariff = async (e: FormEvent) => {
    e.preventDefault();
    setError(null);
    setFieldErrors({});
    setNotice(null);
    try {
      await adminCrudApi.createTariff({
        lotId: selectedLotId,
        type: tariffType,
        ratePaisa: Number(ratePaisa),
        peakRatePaisa: tariffType === 'PEAK' ? Number(peakRatePaisa) : null,
        peakStart: tariffType === 'PEAK' ? peakStart : null,
        peakEnd: tariffType === 'PEAK' ? peakEnd : null,
        graceMinutes: Number(graceMinutes),
      });
      setNotice('Tariff saved.');
      await Promise.all([loadAll(), refreshLots()]);
    } catch (err) {
      handleApiError(err, 'Failed to save tariff');
    }
  };

  const handleCreateUser = async (e: FormEvent) => {
    e.preventDefault();
    setError(null);
    setFieldErrors({});
    setNotice(null);
    try {
      await adminCrudApi.createUser({
        fullName: userFullName.trim(),
        email: userEmail.trim(),
        password: userPassword,
        role: userRole,
        enabled: true,
      });
      setUserFullName('');
      setUserEmail('');
      setUserPassword('');
      setNotice('User created.');
      await loadAll();
    } catch (err) {
      handleApiError(err, 'Failed to create user');
    }
  };

  const handleToggleUserEnabled = async (u: AdminUserDto) => {
    setError(null);
    setNotice(null);
    try {
      await adminCrudApi.patchUser(u.id, { enabled: !u.enabled });
      setNotice(`User ${u.email} ${!u.enabled ? 'enabled' : 'disabled'}.`);
      await loadAll();
    } catch (err) {
      handleApiError(err, 'Failed to update user');
    }
  };

  const handleCreateFlaggedPlate = async (e: FormEvent) => {
    e.preventDefault();
    setError(null);
    setFieldErrors({});
    setNotice(null);
    try {
      await adminCrudApi.createFlaggedPlate({
        plate: flagPlate.trim(),
        reason: flagReason.trim(),
        active: true,
      });
      setFlagPlate('');
      setFlagReason('');
      setNotice('Flagged plate added.');
      await loadAll();
    } catch (err) {
      handleApiError(err, 'Failed to flag plate');
    }
  };

  const handleToggleFlagActive = async (item: AdminFlaggedPlateDto) => {
    setError(null);
    setNotice(null);
    try {
      await adminCrudApi.patchFlaggedPlate(item.id, { active: !item.active });
      setNotice(`Flagged plate ${item.plate} updated.`);
      await loadAll();
    } catch (err) {
      handleApiError(err, 'Failed to update flagged plate');
    }
  };

  const handleDeleteFlagged = async (id: number) => {
    setError(null);
    setNotice(null);
    try {
      await adminCrudApi.deleteFlaggedPlate(id);
      setConfirmDeleteFlagId(null);
      setNotice('Flagged plate removed.');
      await loadAll();
    } catch (err) {
      handleApiError(err, 'Failed to delete flagged plate');
    }
  };

  return (
    <div className="stack-3">
      <div className="page-header">
        <div>
          <div className="row-wrap">
            <Settings size={24} color="#1d4ed8" aria-hidden="true" />
            <h1 className="page-title">Admin Setup &amp; Configuration</h1>
          </div>
          <p className="page-subtitle">
            Manage parking lots, Lot #{selectedLotId} slots &amp; tariffs, user
            accounts, and flagged plates.
          </p>
        </div>
        <button
          type="button"
          className="btn btn-secondary"
          onClick={() => void loadAll()}
          disabled={loading}
        >
          <RefreshCw size={16} aria-hidden="true" />
          <span>Refresh</span>
        </button>
      </div>

      <div className="tabs-bar" role="tablist" aria-label="Admin setup sections">
        {(
          [
            ['lots', 'Lots'],
            ['slots', `Slots (Lot #${selectedLotId})`],
            ['tariffs', `Tariffs (Lot #${selectedLotId})`],
            ['users', 'Users'],
            ['flagged', 'Flagged Plates'],
          ] as Array<[SetupTab, string]>
        ).map(([key, label]) => (
          <button
            key={key}
            type="button"
            role="tab"
            aria-selected={tab === key}
            className={`btn btn-sm ${tab === key ? 'btn-primary' : 'btn-secondary'}`}
            onClick={() => {
              setTab(key);
              setError(null);
              setFieldErrors({});
              setNotice(null);
            }}
          >
            {label}
          </button>
        ))}
      </div>

      {notice && (
        <div className="banner-success" role="status">
          <CheckCircle2 size={18} aria-hidden="true" />
          <span>{notice}</span>
        </div>
      )}

      {error && (
        <div className="banner-error" role="alert">
          <AlertCircle size={18} aria-hidden="true" />
          <span>{error}</span>
        </div>
      )}

      {tab === 'lots' && (
        <div className="grid-2">
          <section className="card stack-2">
            <h2 className="card-title">Parking Lots ({lots.length})</h2>
            <div className="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th>Name</th>
                    <th>Format</th>
                    <th>Status</th>
                    <th>Action</th>
                  </tr>
                </thead>
                <tbody>
                  {lots.map((lot) => (
                    <tr key={lot.id}>
                      <td>
                        <strong>{lot.name}</strong>
                        <div className="field-hint">{lot.address}</div>
                      </td>
                      <td>{lot.plateFormat}</td>
                      <td>{lot.active ? 'Active' : 'Inactive'}</td>
                      <td>
                        <button
                          type="button"
                          className="btn btn-secondary btn-sm"
                          onClick={() => void handleToggleLotActive(lot)}
                        >
                          {lot.active ? 'Deactivate' : 'Activate'}
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </section>

          <section className="card stack-2">
            <h2 className="card-title">Add Parking Lot</h2>
            <form onSubmit={(e) => void handleCreateLot(e)} className="form-grid">
              <div className="field">
                <label htmlFor="lot-name">Lot Name</label>
                <input
                  id="lot-name"
                  className="input"
                  value={lotName}
                  onChange={(e) => setLotName(e.target.value)}
                />
                {fieldErrors.name && <span className="field-error">{fieldErrors.name}</span>}
              </div>
              <div className="field">
                <label htmlFor="lot-addr">Address</label>
                <input
                  id="lot-addr"
                  className="input"
                  value={lotAddress}
                  onChange={(e) => setLotAddress(e.target.value)}
                />
                {fieldErrors.address && (
                  <span className="field-error">{fieldErrors.address}</span>
                )}
              </div>
              <div className="grid-2">
                <div className="field">
                  <label htmlFor="lot-lat">Latitude</label>
                  <input
                    id="lot-lat"
                    type="number"
                    step="0.0001"
                    className="input"
                    value={lotLat}
                    onChange={(e) => setLotLat(e.target.value)}
                  />
                </div>
                <div className="field">
                  <label htmlFor="lot-lng">Longitude</label>
                  <input
                    id="lot-lng"
                    type="number"
                    step="0.0001"
                    className="input"
                    value={lotLng}
                    onChange={(e) => setLotLng(e.target.value)}
                  />
                </div>
              </div>
              <div className="field">
                <label htmlFor="lot-fmt">Plate Format</label>
                <select
                  id="lot-fmt"
                  className="select"
                  value={lotPlateFormat}
                  onChange={(e) => setLotPlateFormat(e.target.value as PlateFormat)}
                >
                  <option value="PAKISTAN">PAKISTAN</option>
                  <option value="BRAZIL">BRAZIL</option>
                  <option value="POLAND">POLAND</option>
                  <option value="ANY">ANY</option>
                </select>
              </div>
              <button type="submit" className="btn btn-primary">
                <Plus size={16} aria-hidden="true" />
                <span>Create Lot</span>
              </button>
            </form>
          </section>
        </div>
      )}

      {tab === 'slots' && (
        <div className="stack-3">
          <div className="grid-2">
            <section className="card stack-2">
              <h2 className="card-title">Add Section (Lot #{selectedLotId})</h2>
              <form onSubmit={(e) => void handleCreateSection(e)} className="row-wrap">
                <input
                  aria-label="Section code"
                  className="input input-inline"
                  value={sectionCode}
                  onChange={(e) => setSectionCode(e.target.value)}
                  placeholder="e.g. B1"
                />
                <button type="submit" className="btn btn-secondary">
                  Add Section
                </button>
              </form>
            </section>

            <section className="card stack-2">
              <h2 className="card-title">Add Slot</h2>
              <form onSubmit={(e) => void handleCreateSlot(e)} className="row-wrap">
                <select
                  aria-label="Section"
                  className="select input-inline"
                  value={slotSectionId}
                  onChange={(e) => setSlotSectionId(e.target.value)}
                >
                  {sections.map((sec) => (
                    <option key={sec.id} value={String(sec.id)}>
                      {sec.code}
                    </option>
                  ))}
                </select>
                <input
                  aria-label="Slot number"
                  type="number"
                  className="input input-inline"
                  style={{ width: '90px' }}
                  value={slotNumber}
                  onChange={(e) => setSlotNumber(e.target.value)}
                />
                <input
                  aria-label="Distance rank"
                  type="number"
                  className="input input-inline"
                  style={{ width: '90px' }}
                  value={slotRank}
                  onChange={(e) => setSlotRank(e.target.value)}
                />
                <button type="submit" className="btn btn-primary">
                  Add Slot
                </button>
              </form>
            </section>
          </div>

          <section className="card stack-2">
            <h2 className="card-title">Lot #{selectedLotId} Slots ({slots.length})</h2>
            <div className="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th>Slot</th>
                    <th>Rank</th>
                    <th>Status</th>
                    <th>Maintenance Toggle</th>
                  </tr>
                </thead>
                <tbody>
                  {slots.map((slot) => (
                    <tr key={slot.id}>
                      <td>
                        <strong>
                          {slot.label ??
                            `${slot.sectionCode ?? `Sec#${slot.sectionId}`}-${String(
                              slot.number
                            ).padStart(2, '0')}`}
                        </strong>
                      </td>
                      <td className="tabular">{slot.distanceRank}</td>
                      <td>
                        <SlotStatusBadge status={slot.status} compact />
                      </td>
                      <td>
                        <button
                          type="button"
                          className="btn btn-secondary btn-sm"
                          onClick={() => void handleToggleSlotClosed(slot)}
                        >
                          {slot.status === 'OUT_OF_SERVICE'
                            ? 'Set Free'
                            : 'Close (Out of Service)'}
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </section>
        </div>
      )}

      {tab === 'tariffs' && (
        <div className="grid-2">
          <section className="card stack-2">
            <h2 className="card-title">Lot #{selectedLotId} Tariffs ({tariffs.length})</h2>
            <div className="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th>Type</th>
                    <th>Base Rate</th>
                    <th>Peak Rate</th>
                    <th>Window (PKT)</th>
                    <th>Grace</th>
                  </tr>
                </thead>
                <tbody>
                  {tariffs.map((t) => (
                    <tr key={t.id}>
                      <td>
                        <strong>{t.type}</strong>
                      </td>
                      <td className="tabular">{formatPaisa(t.ratePaisa)}</td>
                      <td className="tabular">
                        {t.peakRatePaisa !== null ? formatPaisa(t.peakRatePaisa) : '--'}
                      </td>
                      <td className="tabular">
                        {t.peakStart && t.peakEnd
                          ? `${t.peakStart}–${t.peakEnd}`
                          : '--'}
                      </td>
                      <td className="tabular">{t.graceMinutes} min</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </section>

          <section className="card stack-2">
            <h2 className="card-title">Create Tariff (Lot #{selectedLotId})</h2>
            <form onSubmit={(e) => void handleCreateTariff(e)} className="form-grid">
              <div className="field">
                <label htmlFor="tar-type">Tariff Type</label>
                <select
                  id="tar-type"
                  className="select"
                  value={tariffType}
                  onChange={(e) => setTariffType(e.target.value as TariffType)}
                >
                  <option value="HOURLY">HOURLY</option>
                  <option value="FLAT">FLAT</option>
                  <option value="PEAK">PEAK</option>
                </select>
              </div>
              <div className="field">
                <label htmlFor="tar-rate">
                  Base Rate in Paisa ({formatPaisa(Number(ratePaisa))})
                </label>
                <input
                  id="tar-rate"
                  type="number"
                  className="input"
                  value={ratePaisa}
                  onChange={(e) => setRatePaisa(e.target.value)}
                />
              </div>
              {tariffType === 'PEAK' && (
                <>
                  <div className="field">
                    <label htmlFor="tar-peak-rate">
                      Peak Rate in Paisa ({formatPaisa(Number(peakRatePaisa))})
                    </label>
                    <input
                      id="tar-peak-rate"
                      type="number"
                      className="input"
                      value={peakRatePaisa}
                      onChange={(e) => setPeakRatePaisa(e.target.value)}
                    />
                  </div>
                  <div className="grid-2">
                    <div className="field">
                      <label htmlFor="tar-pstart">Peak Start (HH:mm:ss)</label>
                      <input
                        id="tar-pstart"
                        className="input"
                        value={peakStart}
                        onChange={(e) => setPeakStart(e.target.value)}
                      />
                    </div>
                    <div className="field">
                      <label htmlFor="tar-pend">Peak End (HH:mm:ss)</label>
                      <input
                        id="tar-pend"
                        className="input"
                        value={peakEnd}
                        onChange={(e) => setPeakEnd(e.target.value)}
                      />
                    </div>
                  </div>
                </>
              )}
              <div className="field">
                <label htmlFor="tar-grace">Grace Minutes</label>
                <input
                  id="tar-grace"
                  type="number"
                  className="input"
                  value={graceMinutes}
                  onChange={(e) => setGraceMinutes(e.target.value)}
                />
              </div>
              <button type="submit" className="btn btn-primary">
                Save Tariff
              </button>
            </form>
          </section>
        </div>
      )}

      {tab === 'users' && (
        <div className="grid-2">
          <section className="card stack-2">
            <h2 className="card-title">Users ({users.length})</h2>
            <div className="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th>Name &amp; Email</th>
                    <th>Role</th>
                    <th>Status</th>
                    <th>Created</th>
                    <th>Action</th>
                  </tr>
                </thead>
                <tbody>
                  {users.map((u) => (
                    <tr key={u.id}>
                      <td>
                        <strong>{u.fullName}</strong>
                        <div className="field-hint">{u.email}</div>
                      </td>
                      <td>
                        <span className="pill pill-ws-disconnected">{u.role}</span>
                      </td>
                      <td>{u.enabled ? 'Enabled' : 'Disabled'}</td>
                      <td className="field-hint">{formatKarachiDateTime(u.createdAt)}</td>
                      <td>
                        <button
                          type="button"
                          className="btn btn-secondary btn-sm"
                          onClick={() => void handleToggleUserEnabled(u)}
                        >
                          {u.enabled ? 'Disable' : 'Enable'}
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </section>

          <section className="card stack-2">
            <h2 className="card-title">Create User</h2>
            <form onSubmit={(e) => void handleCreateUser(e)} className="form-grid">
              <div className="field">
                <label htmlFor="u-name">Full Name</label>
                <input
                  id="u-name"
                  className="input"
                  value={userFullName}
                  onChange={(e) => setUserFullName(e.target.value)}
                />
                {fieldErrors.fullName && (
                  <span className="field-error">{fieldErrors.fullName}</span>
                )}
              </div>
              <div className="field">
                <label htmlFor="u-email">Email</label>
                <input
                  id="u-email"
                  type="email"
                  className="input"
                  value={userEmail}
                  onChange={(e) => setUserEmail(e.target.value)}
                />
                {fieldErrors.email && (
                  <span className="field-error">{fieldErrors.email}</span>
                )}
              </div>
              <div className="field">
                <label htmlFor="u-pass">Password</label>
                <input
                  id="u-pass"
                  type="password"
                  className="input"
                  value={userPassword}
                  onChange={(e) => setUserPassword(e.target.value)}
                />
                {fieldErrors.password && (
                  <span className="field-error">{fieldErrors.password}</span>
                )}
              </div>
              <div className="field">
                <label htmlFor="u-role">Role</label>
                <select
                  id="u-role"
                  className="select"
                  value={userRole}
                  onChange={(e) => setUserRole(e.target.value as Role)}
                >
                  <option value="DRIVER">DRIVER</option>
                  <option value="GUARD">GUARD</option>
                  <option value="ADMIN">ADMIN</option>
                </select>
              </div>
              <button type="submit" className="btn btn-primary">
                Create User
              </button>
            </form>
          </section>
        </div>
      )}

      {tab === 'flagged' && (
        <div className="grid-2">
          <section className="card stack-2">
            <h2 className="card-title">Flagged Plates ({flaggedPlates.length})</h2>
            {flaggedPlates.length === 0 ? (
              <p className="field-hint" style={{ margin: 0 }}>
                No flagged plates configured.
              </p>
            ) : (
              <div className="stack-2">
                {flaggedPlates.map((fp) => (
                  <div key={fp.id} className="feed-item">
                    <div>
                      <strong>{fp.plate}</strong>{' '}
                      <span
                        className={`pill ${
                          fp.active ? 'severity-HIGH' : 'pill-ws-disconnected'
                        }`}
                      >
                        {fp.active ? 'ACTIVE' : 'INACTIVE'}
                      </span>
                      <div className="field-hint">{fp.reason}</div>
                    </div>

                    {confirmDeleteFlagId === fp.id ? (
                      <div className="row-wrap">
                        <button
                          type="button"
                          className="btn btn-danger btn-sm"
                          onClick={() => void handleDeleteFlagged(fp.id)}
                        >
                          Confirm Delete
                        </button>
                        <button
                          type="button"
                          className="btn btn-secondary btn-sm"
                          onClick={() => setConfirmDeleteFlagId(null)}
                        >
                          Cancel
                        </button>
                      </div>
                    ) : (
                      <div className="row-wrap">
                        <button
                          type="button"
                          className="btn btn-secondary btn-sm"
                          onClick={() => void handleToggleFlagActive(fp)}
                        >
                          {fp.active ? 'Disable' : 'Enable'}
                        </button>
                        <button
                          type="button"
                          className="btn btn-secondary btn-sm"
                          onClick={() => setConfirmDeleteFlagId(fp.id)}
                          aria-label={`Delete flagged plate ${fp.plate}`}
                        >
                          <Trash2 size={14} aria-hidden="true" />
                        </button>
                      </div>
                    )}
                  </div>
                ))}
              </div>
            )}
          </section>

          <section className="card stack-2">
            <h2 className="card-title">Flag a Plate</h2>
            <form onSubmit={(e) => void handleCreateFlaggedPlate(e)} className="form-grid">
              <div className="field">
                <label htmlFor="fp-plate">Plate</label>
                <input
                  id="fp-plate"
                  className="input"
                  value={flagPlate}
                  onChange={(e) => setFlagPlate(e.target.value)}
                  placeholder="BAD999"
                />
                {fieldErrors.plate && (
                  <span className="field-error">{fieldErrors.plate}</span>
                )}
              </div>
              <div className="field">
                <label htmlFor="fp-reason">Reason</label>
                <input
                  id="fp-reason"
                  className="input"
                  value={flagReason}
                  onChange={(e) => setFlagReason(e.target.value)}
                  placeholder="Unpaid past violations"
                />
                {fieldErrors.reason && (
                  <span className="field-error">{fieldErrors.reason}</span>
                )}
              </div>
              <button type="submit" className="btn btn-primary">
                Add Flagged Plate
              </button>
            </form>
          </section>
        </div>
      )}
    </div>
  );
}
